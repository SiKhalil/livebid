package tn.fss.livebid.client.service;

import java.math.BigDecimal;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;
import java.util.logging.Logger;

import javax.naming.NamingException;

import javafx.application.Platform;
import javafx.concurrent.Task;
import javafx.concurrent.Worker;

import jakarta.jms.JMSException;

import tn.fss.livebid.client.distant.PasserelleRmi;
import tn.fss.livebid.client.distant.ServeurIndisponibleException;
import tn.fss.livebid.client.etat.EtatConnexion;
import tn.fss.livebid.client.etat.EtatConnexion.Statut;
import tn.fss.livebid.client.etat.HorlogeServeur;
import tn.fss.livebid.client.etat.MagasinEncheres;
import tn.fss.livebid.client.etat.MagasinNotifications;
import tn.fss.livebid.client.messagerie.AbonneEvenements;
import tn.fss.livebid.commun.distant.ServiceEncheres;
import tn.fss.livebid.commun.dto.DemandeNouvelleEnchere;
import tn.fss.livebid.commun.dto.DetailsEnchere;
import tn.fss.livebid.commun.dto.InfosSession;
import tn.fss.livebid.commun.dto.RecuOffre;
import tn.fss.livebid.commun.dto.ResumeEnchere;
import tn.fss.livebid.commun.evenement.EvenementEnchere;
import tn.fss.livebid.commun.evenement.NotificationUtilisateur;
import tn.fss.livebid.commun.exception.ExceptionLiveBid;
import tn.fss.livebid.commun.exception.SessionInvalideException;
import tn.fss.livebid.commun.messagerie.Destinations;
import tn.fss.livebid.commun.messagerie.LocalisateurJndi;

/**
 * <b>Façade du client</b> : la SEULE classe que les écrans appellent. Elle cache RMI et JMS
 * derrière des méthodes simples, et garantit les deux règles de JavaFX :
 *
 * <ol>
 *   <li><b>Ne jamais bloquer le thread JavaFX.</b> Chaque appel RMI s'exécute dans une
 *       {@link Task} sur un thread de travail ; l'écran reste fluide même si le serveur met
 *       du temps à répondre (ou ne répond pas).</li>
 *   <li><b>Ne toucher à l'écran que depuis le thread JavaFX.</b> Les résultats des tâches
 *       ({@code setOnSucceeded}) et les messages JMS ({@link Platform#runLater}) sont donc
 *       appliqués sur ce thread.</li>
 * </ol>
 *
 * <p>Elle tient aussi l'état observable du client ({@link MagasinEncheres},
 * {@link MagasinNotifications}, {@link EtatConnexion}, {@link HorlogeServeur}). Tous ses
 * champs non finaux ne sont lus et écrits que sur le thread JavaFX.</p>
 */
public final class ServicesClient implements AutoCloseable {

    private static final Logger JOURNAL = Logger.getLogger(ServicesClient.class.getName());

    /** Un appel RMI à exécuter sur un thread de travail. */
    @FunctionalInterface
    private interface AppelRmi<T> {
        T appeler(PasserelleRmi passerelle) throws Exception;
    }

    /** Ce que la connexion prépare en arrière-plan, puis remet au thread JavaFX. */
    private record Connexion(PasserelleRmi passerelle, InfosSession session, AbonneEvenements abonne,
                             String erreurJms, List<ResumeEnchere> encheres) {
    }

    private final MagasinEncheres encheres = new MagasinEncheres();
    private final MagasinNotifications notifications = new MagasinNotifications();
    private final EtatConnexion etat = new EtatConnexion();
    private final HorlogeServeur horloge = new HorlogeServeur();
    private final ExecutorService travail = Executors.newCachedThreadPool(tache -> {
        Thread thread = new Thread(tache, "livebid-travail");
        thread.setDaemon(true);
        return thread;
    });

    // ---- Thread JavaFX uniquement ----
    private PasserelleRmi passerelle;
    private AbonneEvenements abonne;
    private String pseudo;
    private Consumer<String> surSessionPerdue = message -> { };
    private Consumer<NotificationUtilisateur> surNotification = notification -> { };

    // ================================================================== connexion

    /**
     * Connexion complète, en arrière-plan : RMI (session) → JMS (abonnements) → RMI (liste).
     * L'abonnement JMS a lieu AVANT le chargement de la liste : aucun événement ne peut être
     * manqué entre les deux (la règle des versions écarte les doublons).
     *
     * @param adresse « hôte » ou « hôte:port » du serveur RMI
     * @return la tâche, dont l'écran de connexion affiche le message de progression
     */
    public Worker<?> connecter(String adresse, String pseudoDemande, Runnable succes, Consumer<String> echec) {
        String hote = adresse.contains(":") ? adresse.substring(0, adresse.indexOf(':')) : adresse;
        int port = adresse.contains(":") ? Integer.parseInt(adresse.substring(adresse.indexOf(':') + 1))
                : ServiceEncheres.PORT_REGISTRE_DEFAUT;
        // Serveur local : broker de jndi.properties. Serveur distant : broker sur la même machine.
        String urlBroker = hote.equalsIgnoreCase("localhost") || hote.equals("127.0.0.1")
                ? null : Destinations.urlBroker(hote);
        AbonneEvenements.Ecouteur ecouteur = ecouteurJms();

        Task<Connexion> tache = new Task<>() {
            @Override
            protected Connexion call() throws Exception {
                updateMessage("Connexion au serveur d'enchères (RMI)…");
                PasserelleRmi p = new PasserelleRmi(hote, port);
                InfosSession session;
                try {
                    session = p.connecter(pseudoDemande);
                } catch (Exception e) {
                    p.close();
                    throw e;
                }

                updateMessage("Abonnement aux événements en direct (JMS)…");
                AbonneEvenements a = new AbonneEvenements(new LocalisateurJndi(urlBroker), session.pseudo(), ecouteur);
                String erreurJms = null;
                try {
                    a.demarrer();
                } catch (JMSException | NamingException e) {
                    a = null; // le client reste utilisable sans le direct
                    erreurJms = e.getMessage();
                }

                updateMessage("Chargement des enchères…");
                try {
                    return new Connexion(p, session, a, erreurJms, p.listerEncheres());
                } catch (Exception e) {
                    if (a != null) {
                        a.close();
                    }
                    p.close();
                    throw e;
                }
            }
        };
        etat.setRmi(Statut.EN_COURS);
        etat.setJms(Statut.EN_COURS);
        tache.setOnSucceeded(e -> {
            Connexion c = tache.getValue();
            passerelle = c.passerelle();
            abonne = c.abonne();
            pseudo = c.session().pseudo();
            horloge.synchroniser(c.session().heureServeur());
            horloge.demarrer();
            encheres.charger(c.encheres());
            etat.setRmi(Statut.CONNECTE);
            etat.setJms(c.abonne() != null ? Statut.CONNECTE : Statut.DECONNECTE);
            etat.setMessage(c.abonne() != null
                    ? "Connecté — mises à jour en direct actives."
                    : "Connecté, mais le broker JMS est injoignable : pas de mises à jour en direct.");
            if (c.erreurJms() != null) {
                JOURNAL.warning(() -> "JMS indisponible : " + c.erreurJms());
            }
            succes.run();
        });
        tache.setOnFailed(e -> {
            etat.setRmi(Statut.DECONNECTE);
            etat.setJms(Statut.DECONNECTE);
            echec.accept(messageErreur(tache.getException()));
        });
        travail.execute(tache);
        return tache;
    }

    /** Les messages JMS arrivent sur le thread JMS : on les repasse au thread JavaFX. */
    private AbonneEvenements.Ecouteur ecouteurJms() {
        return new AbonneEvenements.Ecouteur() {
            @Override
            public void evenementRecu(EvenementEnchere evenement) {
                Platform.runLater(() -> encheres.appliquer(evenement));
            }

            @Override
            public void notificationRecue(NotificationUtilisateur notification) {
                Platform.runLater(() -> {
                    notifications.ajouter(notification);
                    surNotification.accept(notification);
                });
            }

            @Override
            public void connexionBroker(boolean connecte) {
                Platform.runLater(() -> {
                    etat.setJms(connecte ? Statut.CONNECTE : Statut.DECONNECTE);
                    etat.setMessage(connecte
                            ? "Broker JMS de nouveau joignable : resynchronisation…"
                            : "Broker JMS injoignable : mises à jour en direct suspendues (les offres restent possibles).");
                    if (connecte) {
                        resynchroniser(); // des événements ont pu être manqués pendant la coupure
                    }
                });
            }
        };
    }

    // ================================================================== opérations

    /** Charge le détail d'une enchère (historique compris). */
    public void consulter(long idEnchere) {
        executer(p -> p.consulterEnchere(idEnchere), encheres::appliquerDetails,
                erreur -> etat.setMessage(messageErreur(erreur)));
    }

    /** Propose une offre. Après acceptation, recharge le détail (utile si le direct est coupé). */
    public void placerOffre(long idEnchere, BigDecimal montant, Consumer<RecuOffre> succes, Consumer<Throwable> echec) {
        executer(p -> p.placerOffre(idEnchere, montant), recu -> {
            horloge.synchroniser(recu.heureServeur());
            succes.accept(recu);
            consulter(idEnchere);
        }, echec);
    }

    public void creerEnchere(DemandeNouvelleEnchere demande, Consumer<DetailsEnchere> succes, Consumer<Throwable> echec) {
        executer(p -> p.creerEnchere(demande), details -> {
            encheres.appliquerDetails(details);
            succes.accept(details);
        }, echec);
    }

    /** Recharge la liste et marque les historiques à recharger (après une coupure du direct). */
    public void resynchroniser() {
        executer(PasserelleRmi::listerEncheres, liste -> {
            encheres.charger(liste);
            encheres.marquerDetailsPerimes();
            etat.setMessage("Données resynchronisées avec le serveur.");
        }, erreur -> etat.setMessage(messageErreur(erreur)));
    }

    /**
     * Exécute un appel RMI sur un thread de travail, puis le résultat (ou l'erreur) sur le
     * thread JavaFX. Gère au même endroit les deux pannes communes à tous les appels.
     */
    private <T> void executer(AppelRmi<T> appel, Consumer<T> succes, Consumer<Throwable> echec) {
        PasserelleRmi p = passerelle; // lu sur le thread JavaFX, transmis au thread de travail
        if (p == null) {
            echec.accept(new IllegalStateException("Non connecté."));
            return;
        }
        Task<T> tache = new Task<>() {
            @Override
            protected T call() throws Exception {
                return appel.appeler(p);
            }
        };
        tache.setOnSucceeded(e -> {
            etat.setRmi(Statut.CONNECTE);
            succes.accept(tache.getValue());
        });
        tache.setOnFailed(e -> {
            Throwable erreur = tache.getException();
            if (erreur instanceof SessionInvalideException) {
                perdreSession("Votre session a expiré : veuillez vous reconnecter.");
                return;
            }
            if (erreur instanceof ServeurIndisponibleException) {
                etat.setRmi(Statut.DECONNECTE);
                etat.setMessage(erreur.getMessage());
            }
            echec.accept(erreur);
        });
        travail.execute(tache);
    }

    /** Message lisible pour l'utilisateur. */
    public static String messageErreur(Throwable erreur) {
        if (erreur instanceof ExceptionLiveBid || erreur instanceof ServeurIndisponibleException) {
            return erreur.getMessage();
        }
        return "Erreur inattendue : " + erreur;
    }

    // ================================================================== fin de session

    private void perdreSession(String message) {
        PasserelleRmi p = passerelle;
        AbonneEvenements a = abonne;
        travail.execute(() -> fermer(p, a)); // déconnexion réseau hors du thread JavaFX
        reinitialiser();
        surSessionPerdue.accept(message);
    }

    private void reinitialiser() {
        passerelle = null;
        abonne = null;
        pseudo = null;
        horloge.arreter();
        encheres.vider();
        notifications.vider();
        etat.setRmi(Statut.DECONNECTE);
        etat.setJms(Statut.DECONNECTE);
    }

    /** Fermeture de l'application : déconnexion propre (bloquant quelques instants au plus). */
    @Override
    public void close() {
        fermer(passerelle, abonne);
        travail.shutdownNow();
        horloge.arreter();
    }

    private static void fermer(PasserelleRmi p, AbonneEvenements a) {
        if (a != null) {
            a.close();
        }
        if (p != null) {
            p.close();
        }
    }

    // ================================================================== accès

    public MagasinEncheres encheres() {
        return encheres;
    }

    public MagasinNotifications notifications() {
        return notifications;
    }

    public EtatConnexion etat() {
        return etat;
    }

    public HorlogeServeur horloge() {
        return horloge;
    }

    /** Pseudo de l'utilisateur connecté, ou {@code null}. */
    public String pseudo() {
        return pseudo;
    }

    public void setSurSessionPerdue(Consumer<String> action) {
        this.surSessionPerdue = Objects.requireNonNull(action);
    }

    public void setSurNotification(Consumer<NotificationUtilisateur> action) {
        this.surNotification = Objects.requireNonNull(action);
    }
}

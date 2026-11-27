package tn.fss.livebid.serveur.messagerie;

import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;
import java.util.logging.Logger;

import javax.naming.NamingException;

import jakarta.jms.Connection;
import jakarta.jms.DeliveryMode;
import jakarta.jms.JMSException;
import jakarta.jms.MessageProducer;
import jakarta.jms.Session;

import tn.fss.livebid.commun.dto.ResumeEnchere;
import tn.fss.livebid.commun.evenement.EvenementEnchere;
import tn.fss.livebid.commun.evenement.NotificationUtilisateur;
import tn.fss.livebid.commun.evenement.TypeEvenement;
import tn.fss.livebid.commun.evenement.TypeNotification;
import tn.fss.livebid.commun.messagerie.CodecMessages;
import tn.fss.livebid.commun.messagerie.LocalisateurJndi;
import tn.fss.livebid.serveur.distant.ConvertisseurDto;
import tn.fss.livebid.serveur.domaine.EtatEnchere;
import tn.fss.livebid.serveur.domaine.Offre;
import tn.fss.livebid.serveur.domaine.ResultatCloture;
import tn.fss.livebid.serveur.domaine.ResultatOffre;

/**
 * <b>Producteur JMS</b> du serveur : traduit chaque changement d'état en messages.
 *
 * <table>
 *   <caption>Ce qui est envoyé, et où</caption>
 *   <tr><th>Changement</th><th>Topic public (non persistant)</th><th>Queue privée (persistante)</th></tr>
 *   <tr><td>enchère créée</td><td>ENCHERE_CREEE</td><td>—</td></tr>
 *   <tr><td>offre acceptée</td><td>OFFRE_PLACEE</td><td>SURENCHERI → l'ancien meneur</td></tr>
 *   <tr><td>enchère close, vendue</td><td>ENCHERE_CLOTUREE</td><td>ENCHERE_GAGNEE → gagnant,
 *       ENCHERE_VENDUE → vendeur</td></tr>
 *   <tr><td>enchère close, invendue</td><td>ENCHERE_CLOTUREE</td><td>ENCHERE_INVENDUE → vendeur</td></tr>
 * </table>
 *
 * <h2>Un seul thread dédié</h2>
 * <p>Une {@link Session} JMS n'est <b>pas</b> thread-safe, alors que les changements arrivent
 * depuis de nombreux threads RMI et depuis la minuterie. Toute l'activité JMS est donc
 * <b>confinée</b> à un unique thread ({@code livebid-publication-jms}) : les autres threads se
 * contentent de lui confier une tâche (mise en file non bloquante, faite sous le verrou de
 * l'enchère). Avantages :</p>
 * <ul>
 *   <li>aucun accès réseau sous le verrou d'une enchère : les offres restent rapides ;</li>
 *   <li>la file est traitée dans l'ordre : les messages partent dans l'ordre exact des offres ;</li>
 *   <li>si le broker est lent ou arrêté, seul ce thread attend ; les enchères continuent via RMI.</li>
 * </ul>
 *
 * <h2>Broker absent</h2>
 * <p>Si le broker n'est pas joignable au démarrage, ce thread réessaie toutes les N secondes ;
 * les messages attendent en mémoire dans la file. Une fois connecté, le transport
 * {@code failover:} reconnecte automatiquement en cas de coupure.</p>
 */
public final class PublicateurJms implements PublicateurEvenements, AutoCloseable {

    private static final Logger JOURNAL = Logger.getLogger(PublicateurJms.class.getName());

    private final LocalisateurJndi jndi;
    private final Clock horloge;
    private final Duration delaiNouvelEssai;
    private final ExecutorService fil = Executors.newSingleThreadExecutor(tache -> {
        Thread thread = new Thread(tache, "livebid-publication-jms");
        thread.setDaemon(true);
        return thread;
    });
    private volatile boolean arrete;

    // ---- Objets JMS : utilisés UNIQUEMENT par le thread "livebid-publication-jms" ----
    private Connection connexion;
    private Session session;
    private MessageProducer producteurTopic;
    private MessageProducer producteurQueues;

    /** Durée de vie d'une notification dans le broker : au-delà, elle est jetée (hygiène). */
    private static final Duration DUREE_VIE_NOTIFICATION = Duration.ofHours(24);

    private final String instanceServeur;

    /** Avec un identifiant d'instance tiré au hasard (tests). */
    public PublicateurJms(LocalisateurJndi jndi, Clock horloge, Duration delaiNouvelEssai) {
        this(jndi, horloge, delaiNouvelEssai, java.util.UUID.randomUUID().toString());
    }

    /**
     * @param jndi             accès aux ressources JMS (utilisé uniquement par le thread dédié)
     * @param horloge          horloge du serveur (heure inscrite dans les messages)
     * @param delaiNouvelEssai attente entre deux tentatives si le broker est injoignable
     * @param instanceServeur  identifiant de ce démarrage du serveur, inscrit dans chaque
     *                         notification (les clients ignorent celles d'un démarrage précédent)
     */
    public PublicateurJms(LocalisateurJndi jndi, Clock horloge, Duration delaiNouvelEssai, String instanceServeur) {
        this.jndi = Objects.requireNonNull(jndi, "jndi");
        this.horloge = Objects.requireNonNull(horloge, "horloge");
        this.delaiNouvelEssai = Objects.requireNonNull(delaiNouvelEssai, "delaiNouvelEssai");
        this.instanceServeur = Objects.requireNonNull(instanceServeur, "instanceServeur");
        fil.execute(this::connecterAvecNouveauxEssais); // première tâche de la file
    }

    // ------------------------------------------------------------ PublicateurEvenements
    // Appelées sous le verrou d'une enchère : on construit le message (rapide) et on le
    // confie au thread dédié. Aucun accès réseau ici.

    @Override
    public void enchereCreee(EtatEnchere enchere) {
        EvenementEnchere e = new EvenementEnchere(TypeEvenement.ENCHERE_CREEE,
                ConvertisseurDto.resume(enchere), null, false, null, false, horloge.millis());
        fil.execute(() -> envoyerSurTopic(e));
    }

    @Override
    public void offrePlacee(ResultatOffre resultat) {
        EtatEnchere apres = resultat.apres();
        Offre derniere = apres.offres().getLast();
        long maintenant = horloge.millis();
        EvenementEnchere e = new EvenementEnchere(TypeEvenement.OFFRE_PLACEE, ConvertisseurDto.resume(apres),
                ConvertisseurDto.offre(derniere), resultat.prolongee(), null, false, maintenant);
        NotificationUtilisateur surencheri = resultat.ancienMeneur() == null ? null
                : new NotificationUtilisateur(TypeNotification.SURENCHERI, resultat.ancienMeneur(), apres.id(),
                        apres.titre(), apres.prixActuel(), resultat.encherisseur(), maintenant, instanceServeur);
        fil.execute(() -> {
            envoyerSurTopic(e);
            if (surencheri != null) {
                envoyerDansQueue(surencheri);
            }
        });
    }

    @Override
    public void enchereCloturee(ResultatCloture resultat) {
        EtatEnchere apres = resultat.apres();
        long maintenant = horloge.millis();
        ResumeEnchere resume = ConvertisseurDto.resume(apres);
        EvenementEnchere e = new EvenementEnchere(TypeEvenement.ENCHERE_CLOTUREE, resume, null, false,
                resultat.gagnant(), resultat.vendue(), maintenant);
        List<NotificationUtilisateur> notifications = resultat.vendue()
                ? List.of(
                        new NotificationUtilisateur(TypeNotification.ENCHERE_GAGNEE, resultat.gagnant(), apres.id(),
                                apres.titre(), resultat.prixFinal(), apres.vendeur(), maintenant, instanceServeur),
                        new NotificationUtilisateur(TypeNotification.ENCHERE_VENDUE, apres.vendeur(), apres.id(),
                                apres.titre(), resultat.prixFinal(), resultat.gagnant(), maintenant, instanceServeur))
                : List.of(new NotificationUtilisateur(TypeNotification.ENCHERE_INVENDUE, apres.vendeur(),
                        apres.id(), apres.titre(), resultat.prixFinal(), null, maintenant, instanceServeur));
        fil.execute(() -> {
            envoyerSurTopic(e);
            notifications.forEach(this::envoyerDansQueue);
        });
    }

    // ------------------------------------------------------------ thread dédié

    private void connecterAvecNouveauxEssais() {
        while (!arrete) {
            try {
                connexion = jndi.fabriqueConnexions().createConnection();
                session = connexion.createSession(false, Session.AUTO_ACKNOWLEDGE);
                producteurTopic = session.createProducer(jndi.topicEvenements());
                producteurTopic.setDeliveryMode(DeliveryMode.NON_PERSISTENT);   // prix en direct : périmé vite
                producteurQueues = session.createProducer(null);                 // destination choisie à l'envoi
                producteurQueues.setDeliveryMode(DeliveryMode.PERSISTENT);       // notifications : à ne pas perdre
                producteurQueues.setTimeToLive(DUREE_VIE_NOTIFICATION.toMillis()); // mais pas éternelles
                connexion.start();
                JOURNAL.info("Connecté au broker JMS : publication des événements active.");
                return;
            } catch (JMSException | NamingException e) {
                fermerConnexion();
                JOURNAL.warning(() -> "Broker JMS injoignable (" + e.getMessage() + "). Nouvel essai dans "
                        + delaiNouvelEssai.toSeconds() + " s ; les événements attendent en mémoire.");
                try {
                    Thread.sleep(delaiNouvelEssai.toMillis());
                } catch (InterruptedException interruption) {
                    Thread.currentThread().interrupt();
                    return;
                }
            }
        }
    }

    private void envoyerSurTopic(EvenementEnchere e) {
        if (session == null) {
            JOURNAL.warning(() -> "Événement perdu (pas de connexion au broker) : " + e.type());
            return;
        }
        try {
            producteurTopic.send(CodecMessages.encoder(session, e));
        } catch (JMSException ex) {
            JOURNAL.log(Level.WARNING, "Échec de publication de " + e.type(), ex);
        }
    }

    private void envoyerDansQueue(NotificationUtilisateur n) {
        if (session == null) {
            JOURNAL.warning(() -> "Notification perdue (pas de connexion au broker) : " + n.type());
            return;
        }
        try {
            producteurQueues.send(jndi.queueUtilisateur(n.destinataire()), CodecMessages.encoder(session, n));
        } catch (JMSException | NamingException ex) {
            JOURNAL.log(Level.WARNING, "Échec d'envoi de " + n.type() + " à " + n.destinataire(), ex);
        }
    }

    // ------------------------------------------------------------ arrêt

    /** Envoie ce qui reste dans la file (5 s maximum), puis ferme la connexion. */
    @Override
    public void close() {
        arrete = true;
        fil.shutdown();
        try {
            if (!fil.awaitTermination(5, TimeUnit.SECONDS)) {
                fil.shutdownNow();
            }
        } catch (InterruptedException e) {
            fil.shutdownNow();
            Thread.currentThread().interrupt();
        }
        fermerConnexion();
        try {
            jndi.close();
        } catch (NamingException e) {
            JOURNAL.fine(() -> "Fermeture JNDI : " + e.getMessage());
        }
    }

    private void fermerConnexion() {
        if (connexion != null) {
            try {
                connexion.close(); // ferme aussi la session et les producteurs
            } catch (JMSException e) {
                JOURNAL.fine(() -> "Fermeture JMS : " + e.getMessage());
            }
        }
        connexion = null;
        session = null;
        producteurTopic = null;
        producteurQueues = null;
    }
}

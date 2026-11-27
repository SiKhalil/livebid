package tn.fss.livebid.client.outils;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Arrays;

import javax.naming.NamingException;

import jakarta.jms.JMSException;

import tn.fss.livebid.client.distant.PasserelleRmi;
import tn.fss.livebid.client.distant.ServeurIndisponibleException;
import tn.fss.livebid.client.messagerie.AbonneEvenements;
import tn.fss.livebid.commun.distant.ServiceEncheres;
import tn.fss.livebid.commun.dto.DemandeNouvelleEnchere;
import tn.fss.livebid.commun.dto.DetailsEnchere;
import tn.fss.livebid.commun.dto.InfosSession;
import tn.fss.livebid.commun.dto.RecuEnchereAuto;
import tn.fss.livebid.commun.dto.RecuOffre;
import tn.fss.livebid.commun.dto.ResumeEnchere;
import tn.fss.livebid.commun.dto.VueOffre;
import tn.fss.livebid.commun.evenement.EvenementEnchere;
import tn.fss.livebid.commun.evenement.NotificationUtilisateur;
import tn.fss.livebid.commun.exception.ExceptionLiveBid;
import tn.fss.livebid.commun.exception.OffreRefuseeException;
import tn.fss.livebid.commun.messagerie.Destinations;
import tn.fss.livebid.commun.messagerie.LocalisateurJndi;

/**
 * Client <b>texte</b> de test : permet de vérifier RMI et JMS avec plusieurs processus avant
 * que l'IHM JavaFX existe. Il utilise les mêmes classes que l'IHM ({@link PasserelleRmi},
 * {@link AbonneEvenements}).
 *
 * <ul>
 *   <li>Les commandes ({@code offrir}, {@code creer}…) passent par <b>RMI</b> (synchrone).</li>
 *   <li>Après {@code connecter}, les événements et notifications arrivent tout seuls par
 *       <b>JMS</b> (asynchrone) et s'affichent avec les préfixes « [direct] » et « [pour vous] ».</li>
 * </ul>
 *
 * <p>Usage : {@code client-console.cmd [hôte] [port]}, puis tapez {@code aide}. Si un hôte est
 * donné, le broker est cherché sur la même machine que le serveur.</p>
 */
public final class ClientConsole {

    private static final DateTimeFormatter HEURE =
            DateTimeFormatter.ofPattern("HH:mm:ss").withZone(ZoneId.systemDefault());
    /** Marque BOM ajoutée par certains terminaux en tête d'un texte redirigé. */
    private static final String BOM = String.valueOf((char) 0xFEFF);

    private final PasserelleRmi passerelle;
    private final String urlBroker; // null = celle de jndi.properties
    private AbonneEvenements abonne;
    private String pseudo;
    private long decalageHorloge;   // heure serveur - heure locale (ms)

    private ClientConsole(PasserelleRmi passerelle, String urlBroker) {
        this.passerelle = passerelle;
        this.urlBroker = urlBroker;
        passerelle.setEcouteurPresence(new PasserelleRmi.EcouteurPresence() {
            @Override
            public void serveurJoignable(boolean joignable) {
                afficherAsynchrone(joignable ? "[serveur] de nouveau joignable" : "[serveur] injoignable…");
            }

            @Override
            public void sessionPerdue() {
                afficherAsynchrone("[serveur] session perdue (redémarrage du serveur ?) : tapez « connecter <pseudo> »");
            }
        });
    }

    public static void main(String[] args) throws IOException {
        String hote = args.length > 0 ? args[0] : "localhost";
        int port = args.length > 1 ? Integer.parseInt(args[1]) : ServiceEncheres.PORT_REGISTRE_DEFAUT;
        String urlBroker = args.length > 0 ? Destinations.urlBroker(hote) : null;
        System.out.println("Client console LiveBid — serveur " + hote + ":" + port + ". Tapez « aide ».");

        ClientConsole console;
        try (PasserelleRmi passerelle = new PasserelleRmi(hote, port)) {
            console = new ClientConsole(passerelle, urlBroker);
            try {
                console.boucle();
            } finally {
                if (console.abonne != null) {
                    console.abonne.close();
                }
            }
        }
    }

    private void boucle() throws IOException {
        BufferedReader entree = new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8));
        String ligne;
        invite();
        while ((ligne = entree.readLine()) != null) {
            String[] mots = ligne.replace(BOM, "").strip().split("\\s+");
            if (mots.length == 0 || mots[0].isEmpty()) {
                invite();
                continue;
            }
            if (mots[0].equalsIgnoreCase("quitter")) {
                break;
            }
            try {
                executer(mots);
            } catch (OffreRefuseeException e) {
                System.out.println("✗ Offre refusée (" + e.getRaison() + ") : " + e.getMessage());
            } catch (ExceptionLiveBid e) {
                System.out.println("✗ Refusé : " + e.getMessage());
            } catch (ServeurIndisponibleException e) {
                System.out.println("✗ Problème de connexion : " + e.getMessage());
            } catch (NumberFormatException | ArrayIndexOutOfBoundsException e) {
                System.out.println("✗ Commande mal formée. Tapez « aide ».");
            }
            invite();
        }
        System.out.println("Au revoir.");
    }

    private void executer(String[] mots) throws ExceptionLiveBid, ServeurIndisponibleException {
        switch (mots[0].toLowerCase()) {
            case "aide" -> aide();
            case "connecter" -> {
                InfosSession session = passerelle.connecter(mots[1]);   // RMI : réserve le pseudo
                pseudo = session.pseudo();
                decalageHorloge = session.heureServeur() - System.currentTimeMillis();
                System.out.println("✓ Connecté en tant que " + session.pseudo());
                abonnerJms(session.pseudo(), session.instanceServeur());                            // JMS : direct + notifications
            }
            case "lister" -> {
                var encheres = passerelle.listerEncheres();
                if (encheres.isEmpty()) {
                    System.out.println("(aucune enchère)");
                }
                encheres.forEach(e -> System.out.println(ligne(e)));
            }
            case "creer" -> {
                // creer <prixDepart> <pas> <dureeSecondes> <titre…>
                String titre = String.join(" ", Arrays.copyOfRange(mots, 4, mots.length));
                DetailsEnchere d = passerelle.creerEnchere(new DemandeNouvelleEnchere(titre, "",
                        new BigDecimal(mots[1]), new BigDecimal(mots[2]), null, Long.parseLong(mots[3])));
                System.out.println("✓ Enchère créée : " + ligne(d.resume()));
            }
            case "voir" -> {
                DetailsEnchere d = passerelle.consulterEnchere(Long.parseLong(mots[1]));
                System.out.println(ligne(d.resume()));
                for (VueOffre o : d.offres()) {
                    System.out.println("   " + HEURE.format(Instant.ofEpochMilli(o.horodatage()))
                            + "  " + o.encherisseur() + "  " + o.montant().toPlainString() + " TND");
                }
            }
            case "offrir" -> {
                RecuOffre r = passerelle.placerOffre(Long.parseLong(mots[1]), new BigDecimal(mots[2]));
                System.out.println("✓ Offre acceptée : " + r.montant().toPlainString() + " TND"
                        + (r.prolongee() ? " — enchère PROLONGÉE (anti-sniping)" : "")
                        + ", fin dans " + secondesRestantes(r.fin()) + " s");
                if (!r.meneur().equals(abonnePseudo())) {
                    System.out.println("  … mais aussitôt dépassée par l'enchère automatique de " + r.meneur()
                            + " (" + r.prixActuel().toPlainString() + " TND)");
                }
            }
            case "auto" -> {
                RecuEnchereAuto r = passerelle.definirEnchereAuto(Long.parseLong(mots[1]), new BigDecimal(mots[2]));
                System.out.println("✓ Enchère automatique active jusqu'à " + r.maximum().toPlainString()
                        + " TND — en tête : " + r.meneur() + " à " + r.prixActuel().toPlainString() + " TND");
            }
            default -> System.out.println("Commande inconnue. Tapez « aide ».");
        }
    }

    private String abonnePseudo() {
        return pseudo;
    }

    /** S'abonne au Topic public et à sa Queue privée. Sans broker, le client reste utilisable via RMI. */
    private void abonnerJms(String pseudo, String instanceServeur) {
        try {
            abonne = new AbonneEvenements(new LocalisateurJndi(urlBroker), pseudo, new AbonneEvenements.Ecouteur() {
                @Override
                public void evenementRecu(EvenementEnchere e) {
                    afficherAsynchrone("[direct] " + decrire(e));
                }

                @Override
                public void notificationRecue(NotificationUtilisateur n) {
                    afficherAsynchrone("[pour vous] " + n.message());
                }

                @Override
                public void connexionBroker(boolean connecte) {
                    afficherAsynchrone(connecte ? "[broker] connexion rétablie" : "[broker] connexion perdue…");
                }
            }, instanceServeur);
            abonne.demarrer();
            System.out.println("✓ Abonné aux événements en direct (JMS)");
        } catch (JMSException | NamingException e) {
            abonne = null;
            System.out.println("⚠ Broker JMS injoignable : pas d'événements en direct (" + e.getMessage() + ")");
        }
    }

    private String decrire(EvenementEnchere e) {
        ResumeEnchere r = e.enchere();
        return switch (e.type()) {
            case ENCHERE_CREEE -> "nouvelle enchère #" + r.id() + " « " + r.titre() + " » par " + r.vendeur()
                    + ", départ " + r.prixDepart().toPlainString() + " TND";
            case OFFRE_PLACEE -> "#" + r.id() + " : " + e.derniereOffre().encherisseur()
                    + (e.derniereOffre().automatique() ? " (automatique)" : "") + " offre "
                    + e.derniereOffre().montant().toPlainString() + " TND"
                    + (e.prolongee() ? " — PROLONGÉE, fin dans " + secondesRestantes(r.fin()) + " s" : "");
            case ENCHERE_CLOTUREE -> "#" + r.id() + " « " + r.titre() + " » terminée : "
                    + (e.vendue() ? "vendue à " + e.gagnant() + " pour " + r.prixActuel().toPlainString() + " TND"
                                  : "invendue");
        };
    }

    /** Affichage depuis le thread JMS : synchronisé pour ne pas mélanger deux lignes. */
    private synchronized void afficherAsynchrone(String texte) {
        System.out.println();
        System.out.println("  ⚡ " + texte);
        invite();
    }

    private static void invite() {
        System.out.print("> ");
        System.out.flush();
    }

    private String ligne(ResumeEnchere e) {
        String prix = e.prixActuel() == null
                ? "aucune offre (départ " + e.prixDepart().toPlainString() + ")"
                : e.prixActuel().toPlainString() + " TND par " + e.meneur();
        String etat = e.ouverte() ? "fin dans " + secondesRestantes(e.fin()) + " s" : "TERMINÉE";
        return "#" + e.id() + "  « " + e.titre() + " »  vendeur " + e.vendeur() + "  —  " + prix
                + "  —  min. suivant " + e.minimumProchaineOffre().toPlainString() + "  —  " + etat;
    }

    private long secondesRestantes(long fin) {
        long maintenantServeur = System.currentTimeMillis() + decalageHorloge;
        return Math.max(0, (fin - maintenantServeur) / 1000);
    }

    private static void aide() {
        System.out.println("""
                Commandes (RMI) :
                  connecter <pseudo>                              ouvre une session + abonnement JMS
                  lister                                          toutes les enchères
                  creer <prixDepart> <pas> <dureeSecondes> <titre> crée une enchère
                  voir <id>                                       détail + historique
                  offrir <id> <montant>                           propose une offre
                  auto <id> <maximum>                             enchère automatique (maximum secret)
                  quitter
                Les lignes « ⚡ » arrivent toutes seules par JMS.""");
    }
}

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

import tn.fss.livebid.client.distant.PasserelleRmi;
import tn.fss.livebid.client.distant.ServeurIndisponibleException;
import tn.fss.livebid.commun.distant.ServiceEncheres;
import tn.fss.livebid.commun.dto.DemandeNouvelleEnchere;
import tn.fss.livebid.commun.dto.DetailsEnchere;
import tn.fss.livebid.commun.dto.InfosSession;
import tn.fss.livebid.commun.dto.RecuOffre;
import tn.fss.livebid.commun.dto.ResumeEnchere;
import tn.fss.livebid.commun.dto.VueOffre;
import tn.fss.livebid.commun.exception.ExceptionLiveBid;
import tn.fss.livebid.commun.exception.OffreRefuseeException;

/**
 * Client <b>texte</b> de test (phase 2) : permet de vérifier RMI avec plusieurs processus
 * avant que l'IHM JavaFX existe. Il passe par la même {@link PasserelleRmi} que l'IHM.
 *
 * <p>Usage : {@code client-console.cmd [hôte] [port]}, puis tapez {@code aide}.</p>
 */
public final class ClientConsole {

    private static final DateTimeFormatter HEURE =
            DateTimeFormatter.ofPattern("HH:mm:ss").withZone(ZoneId.systemDefault());

    private final PasserelleRmi passerelle;
    private long decalageHorloge; // heure serveur - heure locale (ms)

    private ClientConsole(PasserelleRmi passerelle) {
        this.passerelle = passerelle;
    }

    public static void main(String[] args) throws IOException {
        String hote = args.length > 0 ? args[0] : "localhost";
        int port = args.length > 1 ? Integer.parseInt(args[1]) : ServiceEncheres.PORT_REGISTRE_DEFAUT;
        System.out.println("Client console LiveBid — serveur " + hote + ":" + port + ". Tapez « aide ».");

        try (PasserelleRmi passerelle = new PasserelleRmi(hote, port)) {
            new ClientConsole(passerelle).boucle();
        }
    }

    private void boucle() throws IOException {
        BufferedReader entree = new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8));
        String ligne;
        System.out.print("> ");
        while ((ligne = entree.readLine()) != null) {
            // ﻿ : marque BOM ajoutée par certains terminaux quand on redirige du texte
            String[] mots = ligne.replace("﻿", "").strip().split("\\s+");
            if (mots.length == 0 || mots[0].isEmpty()) {
                System.out.print("> ");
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
            System.out.print("> ");
        }
        System.out.println("Au revoir.");
    }

    private void executer(String[] mots) throws ExceptionLiveBid, ServeurIndisponibleException {
        switch (mots[0].toLowerCase()) {
            case "aide" -> aide();
            case "connecter" -> {
                InfosSession session = passerelle.connecter(mots[1]);
                decalageHorloge = session.heureServeur() - System.currentTimeMillis();
                System.out.println("✓ Connecté en tant que " + session.pseudo());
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
            }
            default -> System.out.println("Commande inconnue. Tapez « aide ».");
        }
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
                Commandes :
                  connecter <pseudo>                              ouvre une session
                  lister                                          toutes les enchères
                  creer <prixDepart> <pas> <dureeSecondes> <titre> crée une enchère
                  voir <id>                                       détail + historique
                  offrir <id> <montant>                           propose une offre
                  quitter""");
    }
}

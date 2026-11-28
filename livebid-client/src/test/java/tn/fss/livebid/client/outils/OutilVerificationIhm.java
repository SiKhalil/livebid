package tn.fss.livebid.client.outils;

import java.awt.image.BufferedImage;
import java.io.File;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

import javax.imageio.ImageIO;

import javafx.application.Application;
import javafx.application.Platform;
import javafx.geometry.Bounds;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.ComboBox;
import javafx.scene.control.DialogPane;
import javafx.scene.control.Label;
import javafx.scene.control.Labeled;
import javafx.scene.control.ListView;
import javafx.scene.control.TextField;
import javafx.scene.image.PixelReader;
import javafx.scene.image.WritableImage;
import javafx.scene.input.KeyCode;
import javafx.scene.input.MouseButton;
import javafx.scene.robot.Robot;
import javafx.scene.text.Text;
import javafx.stage.Stage;
import javafx.stage.Window;

import tn.fss.livebid.client.ApplicationClient;
import tn.fss.livebid.client.distant.PasserelleRmi;
import tn.fss.livebid.client.ihm.VueConnexion;
import tn.fss.livebid.client.ihm.VuePrincipale;
import tn.fss.livebid.commun.dto.DemandeNouvelleEnchere;

/**
 * Outil de DÉVELOPPEMENT : vérifie la checklist de l'IHM ({@code docs/TESTING.md} §3.2) sur la
 * VRAIE application ({@link ApplicationClient}), avec de vrais clics de souris et de vraies
 * touches (Entrée, Alt+F4) envoyés par le système ({@link Robot}). Le texte des champs est
 * écrit par programme (le clavier AZERTY rendrait la frappe des chiffres peu fiable).
 *
 * <p>Prérequis : broker et serveur démarrés sur cette machine. Usage :
 * {@code OutilVerificationIhm <dossier des captures>}. Code de sortie : nombre d'échecs.</p>
 */
public final class OutilVerificationIhm {

    private static final List<String> RESULTATS = Collections.synchronizedList(new ArrayList<>());
    private static int echecs;
    private static File dossier;
    private static Robot robot;
    private static Stage fenetre;
    private static volatile long debutFermeture;

    private OutilVerificationIhm() {
    }

    public static void main(String[] args) throws Exception {
        dossier = new File(args[0]);
        dossier.mkdirs();
        Thread scenario = new Thread(OutilVerificationIhm::scenario, "verification-ihm");
        scenario.setDaemon(true);
        scenario.start();
        Application.launch(ApplicationClient.class, "localhost"); // rend la main quand l'application est fermée

        long duree = System.currentTimeMillis() - debutFermeture;
        if (debutFermeture > 0) {
            verifier("Fermer : l'application se termine", duree < 5000, "terminée " + duree + " ms après Alt+F4");
        }
        try (PasserelleRmi alice = new PasserelleRmi("localhost", 1099)) {
            alice.connecter("alice"); // possible seulement si la fermeture a bien déconnecté la session
            verifier("Fermer : la session est libérée sur le serveur", true, "« alice » de nouveau disponible");
        } catch (Exception e) {
            verifier("Fermer : la session est libérée sur le serveur", false, e.toString());
        }

        StringBuilder rapport = new StringBuilder();
        RESULTATS.forEach(r -> rapport.append(r).append(System.lineSeparator()));
        rapport.append(echecs == 0 ? "TOUT EST OK" : echecs + " ÉCHEC(S)").append(System.lineSeparator());
        Files.writeString(new File(dossier, "rapport.txt").toPath(), rapport, StandardCharsets.UTF_8);
        System.exit(echecs);
    }

    private static void scenario() {
        try (PasserelleRmi sami = new PasserelleRmi("localhost", 1099);
             PasserelleRmi bob = new PasserelleRmi("localhost", 1099)) {
            sami.connecter("sami");
            bob.connecter("bob");
            long montre = sami.creerEnchere(new DemandeNouvelleEnchere("Montre ancienne", "", new BigDecimal("50"),
                    new BigDecimal("5"), null, 600)).resume().id();
            long vase = sami.creerEnchere(new DemandeNouvelleEnchere("Vase en céramique", "", new BigDecimal("30"),
                    new BigDecimal("5"), null, 600)).resume().id();
            sami.creerEnchere(new DemandeNouvelleEnchere("Bougie parfumée", "", new BigDecimal("10"),
                    BigDecimal.ONE, null, 30));

            attendre(30, () -> Window.getWindows().stream().anyMatch(w -> w instanceof Stage s
                    && s.getScene() != null && s.getScene().getRoot() instanceof VueConnexion));
            surFx(() -> {
                robot = new Robot();
                fenetre = (Stage) Window.getWindows().getFirst();
                fenetre.toFront();
            });
            pause(800);
            connexion();
            nouvelleEnchere();
            encherir(montre);
            enchereAuto(montre, bob);
            alertes(vase, bob);
            filtres();
            tailleMinimale(montre);

            // ---- fermeture avec Alt+F4 (comme un utilisateur)
            cliquer(() -> noeud(".logo"));
            surFx(() -> {
                debutFermeture = System.currentTimeMillis();
                robot.keyPress(KeyCode.ALT);
                robot.keyPress(KeyCode.F4);
                robot.keyRelease(KeyCode.F4);
                robot.keyRelease(KeyCode.ALT);
            });
            pause(8000);
            verifier("Fermer : Alt+F4 ferme la fenêtre", false, "toujours ouverte après 8 s");
            Platform.exit();
        } catch (Throwable e) {
            verifier("Déroulement du scénario", false, e.toString());
            e.printStackTrace();
            Platform.exit();
        }
    }

    // ------------------------------------------------------------------ étapes

    private static void connexion() throws InterruptedException {
        TextField pseudo = lire(() -> (TextField) new ArrayList<>(racine().lookupAll(".text-field")).get(1));
        ButtonBase connecter = lire(() -> bouton("Se connecter"));
        cliquer(() -> pseudo);
        for (String invalide : new String[] {"", "ab", "al ice", "alice!"}) {
            ecrire(pseudo, invalide);
            verifier("Connexion : pseudo « " + invalide + " » refusé", lire(connecter::isDisabled), "bouton grisé");
        }
        ecrire(pseudo, "bob"); // déjà connecté par ailleurs
        touche(KeyCode.ENTER);
        attendre(15, () -> !lire(() -> ((Label) noeud(".message-erreur")).getText()).isEmpty());
        verifier("Connexion : pseudo déjà pris", true, "message « " + lire(() -> ((Label) noeud(".message-erreur")).getText()) + " »");
        cliquer(() -> pseudo);
        ecrire(pseudo, "alice");
        verifier("Connexion : pseudo valide accepté", !lire(connecter::isDisabled), "bouton actif");
        cliquer(() -> connecter);
        attendre(20, () -> racine() instanceof VuePrincipale);
        verifier("Connexion : ouverture de la fenêtre principale", true, "connecté en tant que alice");
        pause(1500);
    }

    private static void nouvelleEnchere() throws InterruptedException {
        cliquer(() -> bouton("+ Nouvelle enchère"));
        attendre(10, () -> dialogue() != null);
        DialogPane d = lire(OutilVerificationIhm::dialogue);
        List<TextField> champs = lire(() -> new ArrayList<>(d.lookupAll(".text-field")).stream()
                .map(n -> (TextField) n).toList());
        TextField titre = champs.get(0);
        TextField prix = champs.get(1);
        TextField reserve = champs.get(3);
        Button creer = lire(() -> (Button) d.lookupButton(d.getButtonTypes().getFirst()));
        Supplier<String> message = () -> lire(() -> ((Label) d.lookup(".message-erreur")).getText());

        verifier("Nouvelle enchère : formulaire vide", lire(creer::isDisabled), "« Créer » grisé");
        cliquer(() -> titre);
        ecrire(titre, "Lampe de bureau");
        ecrire(prix, "-5");
        verifier("Nouvelle enchère : prix négatif", lire(creer::isDisabled), "« " + message.get() + " »");
        ecrire(prix, "100");
        ecrire(reserve, "50");
        verifier("Nouvelle enchère : réserve < départ", lire(creer::isDisabled), "« " + message.get() + " »");
        ecrire(titre, "   ");
        verifier("Nouvelle enchère : titre vide", lire(creer::isDisabled), "« " + message.get() + " »");
        ecrire(titre, "Lampe de bureau");
        ecrire(reserve, "");
        surFx(() -> ((ComboBox<?>) d.lookup(".combo-box")).getSelectionModel().select(3)); // 5 minutes
        verifier("Nouvelle enchère : formulaire valide", !lire(creer::isDisabled), "« Créer » actif");
        cliquer(() -> creer);
        attendre(10, () -> texteVisible("Enchère créée"));
        verifier("Nouvelle enchère : création", lire(() -> dialogue() == null), "toast « Enchère créée », formulaire fermé");
        pause(500);
    }

    private static void encherir(long montre) throws InterruptedException {
        surFx(() -> ((VuePrincipale) racine()).selectionner(montre));
        pause(1500);
        TextField montant = lire(() -> (TextField) noeud(".zone-offre .text-field"));
        ButtonBase encherir = lire(() -> bouton("Enchérir"));

        cliquer(() -> montant);
        ecrire(montant, "20");
        cliquer(() -> encherir);
        pause(500);
        verifier("Enchérir : montant sous le minimum", retour().contains("minimum"), "« " + retour() + " »");
        cliquer(() -> montant);
        ecrire(montant, "abc");
        cliquer(() -> encherir);
        pause(500);
        verifier("Enchérir : texte non numérique", retour().contains("invalide"), "« " + retour() + " »");
        cliquer(() -> montant);
        ecrire(montant, "50");
        cliquer(() -> bouton("+ pas"));
        verifier("Enchérir : bouton « + pas »", lire(montant::getText).equals("55"), "50 → " + lire(montant::getText));
        cliquer(() -> montant);
        ecrire(montant, "50");
        touche(KeyCode.ENTER);
        attendre(10, () -> retour().contains("acceptée"));
        verifier("Enchérir : touche Entrée envoie l'offre", true, "« " + retour() + " »");
        pause(800);
    }

    private static void enchereAuto(long montre, PasserelleRmi bob) throws Exception {
        TextField maximum = lire(() -> (TextField) noeud(".zone-auto .text-field"));
        ButtonBase activer = lire(() -> bouton("Activer"));
        cliquer(() -> maximum);
        ecrire(maximum, "abc");
        cliquer(() -> activer);
        pause(400);
        verifier("Enchère automatique : maximum invalide", retour().contains("invalide"), "« " + retour() + " »");
        cliquer(() -> maximum);
        ecrire(maximum, "52");
        cliquer(() -> activer);
        pause(400);
        verifier("Enchère automatique : maximum trop bas", retour().contains("au moins"), "« " + retour() + " »");
        cliquer(() -> maximum);
        ecrire(maximum, "100");
        cliquer(() -> activer);
        attendre(10, () -> retour().contains("active jusqu"));
        verifier("Enchère automatique : activation", lire(activer::getText).equals("Relever"),
                "« " + retour() + " » ; le bouton devient « Relever »");
        cliquer(() -> maximum);
        ecrire(maximum, "150");
        cliquer(() -> activer);
        attendre(10, () -> retour().contains("150"));
        verifier("Enchère automatique : relèvement", true, "« " + retour() + " »");
        bob.placerOffre(montre, new BigDecimal("70"));
        attendre(10, () -> lire(() -> ((Label) noeud(".detail-valeur")).getText()).startsWith("alice"));
        verifier("Enchère automatique : réponse du serveur à une offre de bob", true,
                "alice reste en tête, prix " + lire(() -> ((Label) noeud(".detail-prix")).getText()));
    }

    private static void alertes(long vase, PasserelleRmi bob) throws Exception {
        surFx(() -> ((VuePrincipale) racine()).selectionner(vase));
        pause(1200);
        offreIhm("30");
        bob.placerOffre(vase, new BigDecimal("40"));
        attendre(10, () -> texteVisible("Vous avez été surenchéri"));
        pause(1000);
        verifier("Alertes : toast et compteur", texteAlertes().equals("Alertes (1)"),
                "toast « Vous avez été surenchéri », bouton « " + texteAlertes() + " »");

        cliquer(() -> noeud(".bouton-alertes"));
        pause(600);
        int nb = lire(() -> ((ListView<?>) noeud(".panneau-alertes .list-view")).getItems().size());
        verifier("Alertes : ouverture du panneau", lire(() -> noeud(".panneau-alertes").isVisible()) && nb >= 1
                && texteAlertes().equals("Alertes"), nb + " alerte(s) affichée(s), compteur remis à zéro");

        offreIhm("45");
        bob.placerOffre(vase, new BigDecimal("50"));
        attendre(10, () -> texteAlertes().equals("Alertes (1)"));
        cliquer(() -> bouton("Tout marquer comme lu"));
        pause(400);
        verifier("Alertes : « Tout marquer comme lu »", texteAlertes().equals("Alertes"), "compteur remis à zéro");
        cliquer(() -> noeud(".bouton-alertes"));
        pause(500);
    }

    private static void filtres() throws InterruptedException {
        attendre(40, () -> lire(() -> ((VuePrincipale) racine()).lookupAll(".carte-temps").stream()
                .anyMatch(n -> ((Label) n).getText().equals("terminée"))));
        int toutes = nombreDansMarche();
        cliquer(() -> bouton("Ouvertes"));
        int ouvertes = nombreDansMarche();
        verifier("Filtres : « Ouvertes »", ouvertes == toutes - 1, toutes + " enchères → " + ouvertes + " (la bougie est terminée)");
        cliquer(() -> bouton("Mes ventes"));
        verifier("Filtres : « Mes ventes »", nombreDansMarche() == 1 && texteVisible("Lampe de bureau"),
                nombreDansMarche() + " enchère (la lampe d'alice)");
        cliquer(() -> bouton("En tête"));
        verifier("Filtres : « En tête »", nombreDansMarche() == 1 && texteVisible("Montre ancienne"),
                nombreDansMarche() + " enchère (la montre, tenue par l'enchère automatique)");
        cliquer(() -> bouton("Toutes"));
        TextField recherche = lire(() -> (TextField) noeud(".vue-marche .text-field"));
        cliquer(() -> recherche);
        ecrire(recherche, "VASE");
        verifier("Recherche : « VASE » (sans tenir compte des majuscules)", nombreDansMarche() == 1, nombreDansMarche() + " résultat");
        ecrire(recherche, "");
        verifier("Recherche : champ vidé", nombreDansMarche() == toutes, toutes + " enchères");
    }

    private static void tailleMinimale(long montre) throws InterruptedException {
        surFx(() -> ((VuePrincipale) racine()).selectionner(montre)); // le détail affiché, pas l'écran vide
        surFx(() -> {
            fenetre.setWidth(100);   // la fenêtre refuse de descendre sous son minimum
            fenetre.setHeight(100);
        });
        pause(1000);
        String taille = lire(() -> (int) fenetre.getWidth() + " × " + (int) fenetre.getHeight());
        verifier("Taille minimale : 900 × 600 imposée", lire(() -> fenetre.getWidth() >= 900 && fenetre.getHeight() >= 600), taille);
        List<String> tronques = lire(OutilVerificationIhm::textesTronques);
        tronques.addAll(lire(OutilVerificationIhm::defilementHorizontal));
        capturer("taille-minimale.png");
        verifier("Taille minimale : aucun texte tronqué", tronques.isEmpty(), tronques.isEmpty() ? "capture taille-minimale.png" : tronques.toString());
        cliquer(() -> noeud(".bouton-alertes"));
        pause(800);
        tronques = lire(OutilVerificationIhm::textesTronques);
        tronques.addAll(lire(OutilVerificationIhm::defilementHorizontal));
        capturer("taille-minimale-alertes.png");
        verifier("Taille minimale + panneau d'alertes : aucun texte tronqué", tronques.isEmpty(),
                tronques.isEmpty() ? "capture taille-minimale-alertes.png" : tronques.toString());
        cliquer(() -> noeud(".bouton-alertes"));
        pause(400);
    }

    // ------------------------------------------------------------------ actions

    /** Offre envoyée par les contrôles du détail. */
    private static void offreIhm(String valeur) throws InterruptedException {
        TextField montant = lire(() -> (TextField) noeud(".zone-offre .text-field"));
        cliquer(() -> montant);
        ecrire(montant, valeur);
        cliquer(() -> bouton("Enchérir"));
        attendre(10, () -> retour().contains("Offre de " + valeur + " TND acceptée"));
        pause(500);
    }

    /** Vrai clic de souris au centre du nœud. */
    private static void cliquer(Supplier<Node> cible) throws InterruptedException {
        surFx(() -> {
            Node n = cible.get();
            Bounds b = n.localToScreen(n.getBoundsInLocal());
            robot.mouseMove(b.getCenterX(), b.getCenterY());
            robot.mouseClick(MouseButton.PRIMARY);
        });
        pause(350);
    }

    private static void touche(KeyCode code) throws InterruptedException {
        surFx(() -> robot.keyType(code));
        pause(350);
    }

    private static void ecrire(TextField champ, String texte) throws InterruptedException {
        surFx(() -> champ.setText(texte));
        pause(150);
    }

    // ------------------------------------------------------------------ lecture de l'écran

    private static Parent racine() {
        return fenetre.getScene().getRoot();
    }

    private static Node noeud(String selecteur) {
        Node n = racine().lookup(selecteur);
        if (n == null) {
            throw new IllegalStateException("introuvable : " + selecteur);
        }
        return n;
    }

    private static ButtonBase bouton(String texte) {
        return tous(racine()).stream().filter(n -> n instanceof ButtonBase b && texte.equals(b.getText()))
                .map(n -> (ButtonBase) n).findFirst()
                .orElseThrow(() -> new IllegalStateException("bouton introuvable : " + texte));
    }

    private static DialogPane dialogue() {
        return Window.getWindows().stream().filter(w -> w != fenetre && w.isShowing() && w.getScene() != null
                        && w.getScene().getRoot() instanceof DialogPane)
                .map(w -> (DialogPane) w.getScene().getRoot()).findFirst().orElse(null);
    }

    private static String retour() {
        return lire(() -> ((Label) noeud(".retour")).getText());
    }

    private static String texteAlertes() {
        return lire(() -> ((Labeled) noeud(".bouton-alertes")).getText());
    }

    private static int nombreDansMarche() {
        return lire(() -> ((ListView<?>) noeud(".vue-marche .list-view")).getItems().size());
    }

    private static boolean texteVisible(String texte) {
        return lire(() -> tous(racine()).stream().anyMatch(n -> n instanceof Labeled l && visible(l)
                && l.getText() != null && l.getText().contains(texte)));
    }

    /** Textes affichés avec « … » parce que la place manque. */
    private static List<String> textesTronques() {
        List<String> tronques = new ArrayList<>();
        for (Node n : tous(racine())) {
            if (n instanceof Labeled l && visible(l) && l.getText() != null && !l.getText().isEmpty()) {
                for (Node enfant : l.getChildrenUnmodifiable()) {
                    if (enfant instanceof Text t && !t.getText().equals(l.getText())) {
                        tronques.add("« " + l.getText() + " » affiché « " + t.getText() + " »");
                    }
                }
            }
        }
        return tronques;
    }

    /** Une barre de défilement horizontale dans une liste = du contenu coupé à droite. */
    private static List<String> defilementHorizontal() {
        List<String> barres = new ArrayList<>();
        for (Node n : racine().lookupAll(".list-view .scroll-bar")) {
            if (n instanceof javafx.scene.control.ScrollBar b && b.getOrientation() == javafx.geometry.Orientation.HORIZONTAL
                    && visible(b)) {
                barres.add("barre de défilement horizontale dans " + (b.getParent() != null ? "une liste" : "?"));
            }
        }
        return barres;
    }

    private static boolean visible(Node n) {
        for (Node p = n; p != null; p = p.getParent()) {
            if (!p.isVisible()) {
                return false;
            }
        }
        return n.getScene() != null;
    }

    private static List<Node> tous(Parent parent) {
        List<Node> resultat = new ArrayList<>();
        for (Node n : parent.getChildrenUnmodifiable()) {
            resultat.add(n);
            if (n instanceof Parent p) {
                resultat.addAll(tous(p));
            }
        }
        return resultat;
    }

    private static void capturer(String nom) throws InterruptedException {
        surFx(() -> {
            WritableImage image = fenetre.getScene().snapshot(null);
            int l = (int) image.getWidth();
            int h = (int) image.getHeight();
            BufferedImage sortie = new BufferedImage(l, h, BufferedImage.TYPE_INT_ARGB);
            PixelReader pixels = image.getPixelReader();
            for (int y = 0; y < h; y++) {
                for (int x = 0; x < l; x++) {
                    sortie.setRGB(x, y, pixels.getArgb(x, y));
                }
            }
            try {
                ImageIO.write(sortie, "png", new File(dossier, nom));
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        });
    }

    // ------------------------------------------------------------------ outils

    private static synchronized void verifier(String nom, boolean ok, String detail) {
        if (!ok) {
            echecs++;
        }
        String ligne = (ok ? "[OK]    " : "[ÉCHEC] ") + nom + " — " + detail;
        RESULTATS.add(ligne);
        System.out.println(ligne);
    }

    private static <T> T lire(Supplier<T> surFx) {
        if (Platform.isFxApplicationThread()) {
            return surFx.get();
        }
        Object[] resultat = new Object[1];
        RuntimeException[] erreur = new RuntimeException[1];
        try {
            surFx(() -> {
                try {
                    resultat[0] = surFx.get();
                } catch (RuntimeException e) {
                    erreur[0] = e;
                }
            });
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        if (erreur[0] != null) {
            throw erreur[0];
        }
        @SuppressWarnings("unchecked")
        T valeur = (T) resultat[0];
        return valeur;
    }

    private static void attendre(int secondes, BooleanSupplier condition) throws InterruptedException {
        long limite = System.currentTimeMillis() + secondes * 1000L;
        while (true) {
            try {
                if (condition.getAsBoolean()) {
                    return;
                }
            } catch (IllegalStateException e) {
                // nœud pas encore affiché : on réessaie
            }
            if (System.currentTimeMillis() > limite) {
                throw new IllegalStateException("délai de " + secondes + " s dépassé");
            }
            Thread.sleep(200);
        }
    }

    private static void surFx(Runnable action) throws InterruptedException {
        CountDownLatch fait = new CountDownLatch(1);
        Platform.runLater(() -> {
            try {
                action.run();
            } finally {
                fait.countDown();
            }
        });
        if (!fait.await(10, TimeUnit.SECONDS)) {
            throw new IllegalStateException("thread JavaFX bloqué");
        }
    }

    private static void pause(long ms) throws InterruptedException {
        Thread.sleep(ms);
    }

}

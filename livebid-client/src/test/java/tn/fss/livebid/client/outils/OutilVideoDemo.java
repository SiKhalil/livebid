package tn.fss.livebid.client.outils;

import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

import javafx.application.Application;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.ComboBox;
import javafx.scene.control.DialogPane;
import javafx.scene.control.Label;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.stage.Screen;
import javafx.stage.Stage;
import javafx.stage.StageStyle;
import javafx.stage.Window;

import tn.fss.livebid.client.distant.PasserelleRmi;
import tn.fss.livebid.client.etat.EtatConnexion;
import tn.fss.livebid.client.etat.LigneEnchere;
import tn.fss.livebid.client.ihm.VuePrincipale;
import tn.fss.livebid.client.service.ServicesClient;
import tn.fss.livebid.commun.dto.DemandeNouvelleEnchere;

/**
 * Outil de DÉVELOPPEMENT : joue et enregistre la vidéo de démonstration (≈ 2 min 45).
 * Une fenêtre plein écran : diapositive de titre, architecture, puis les VRAIS clients JavaFX
 * d'alice et de bob côte à côte, avec une légende en bas. carol et sami sont des clients RMI
 * sans fenêtre. La fenêtre s'enregistre elle-même avec ffmpeg.
 *
 * <p>Prérequis : broker et serveur démarrés. Usage :
 * {@code OutilVideoDemo <ffmpeg.exe> <fichier .mp4> <dossier d'ActiveMQ>}.</p>
 */
public final class OutilVideoDemo extends Application {

    private static String ffmpeg;
    private static File sortie;
    private static File activeMq;

    private Stage fenetre;
    private BorderPane cadre;
    private Label legende;
    private ServicesClient alice;
    private ServicesClient bob;
    private VuePrincipale vueAlice;
    private VuePrincipale vueBob;
    private Process enregistreur;

    /** Lanceur séparé : la classe du main ne doit pas hériter d'Application. */
    public static final class Lanceur {
        private Lanceur() {
        }

        public static void main(String[] args) {
            ffmpeg = args[0];
            sortie = new File(args[1]);
            activeMq = new File(args[2]);
            Application.launch(OutilVideoDemo.class, args);
        }
    }

    @Override
    public void start(Stage stage) {
        fenetre = stage;
        legende = new Label();
        legende.setWrapText(true);
        legende.setStyle("-fx-text-fill: white; -fx-font-size: 21px; -fx-font-weight: 600;");
        StackPane bandeau = new StackPane(legende);
        bandeau.setStyle("-fx-background-color: #0f172a;");
        bandeau.setPadding(new Insets(14, 28, 14, 28));
        bandeau.setMinHeight(86);
        StackPane.setAlignment(legende, Pos.CENTER_LEFT);
        cadre = new BorderPane(diapositiveTitre());
        cadre.setBottom(bandeau);

        var ecran = Screen.getPrimary().getBounds();
        Scene scene = new Scene(cadre, ecran.getWidth(), ecran.getHeight());
        scene.getStylesheets().add(Objects.requireNonNull(
                getClass().getResource("/tn/fss/livebid/client/ihm/livebid.css")).toExternalForm());
        stage.initStyle(StageStyle.UNDECORATED);
        stage.setX(ecran.getMinX());
        stage.setY(ecran.getMinY());
        stage.setAlwaysOnTop(true);
        stage.setTitle("LiveBid — vidéo");
        stage.setScene(scene);
        stage.show();

        alice = new ServicesClient();
        bob = new ServicesClient();
        new Thread(this::scenario, "video-demo").start();
    }

    private void scenario() {
        try (PasserelleRmi sami = new PasserelleRmi("localhost", 1099);
             PasserelleRmi carol = new PasserelleRmi("localhost", 1099)) {
            sami.connecter("sami");
            carol.connecter("carol");
            long appareil = sami.creerEnchere(new DemandeNouvelleEnchere("Appareil photo vintage",
                    "Argentique 35 mm des années 70.", new BigDecimal("100"), new BigDecimal("5"), null, 900))
                    .resume().id();
            connecter(alice, "alice");
            connecter(bob, "bob");
            surFx(() -> {
                vueAlice = new VuePrincipale(alice);
                vueBob = new VuePrincipale(bob);
            });

            demarrerEnregistrement();
            pause(1500);

            // ---------------------------------------------------------------- 0:00 titre
            legende("Mini-projet « Développement d'applications réparties » — LSI3 1.2");
            pause(6000);

            // ---------------------------------------------------------------- 0:08 architecture
            surFx(() -> cadre.setCenter(diapositiveArchitecture()));
            legende("Trois sortes de processus, qui peuvent tourner sur des machines différentes : "
                    + "des clients JavaFX, un serveur et un broker JMS.");
            pause(8000);
            legende("RMI pour les commandes qui attendent une réponse ; JMS pour tout ce qui est poussé vers "
                    + "les clients ; JNDI pour trouver le broker et ses destinations par leur nom.");
            pause(9500);

            // ---------------------------------------------------------------- 0:28 démo
            surFx(() -> cadre.setCenter(ecranDemo()));
            surFx(() -> vueAlice.selectionner(appareil));
            legende("Démonstration : alice (à gauche) et bob (à droite), chacun avec son client JavaFX. "
                    + "Voyants RMI et JMS au vert : les deux canaux sont connectés.");
            pause(5500);

            // création d'une enchère par le formulaire
            legende("alice met un vélo aux enchères : le formulaire vérifie la saisie, puis la demande part par RMI.");
            Platform.runLater(() -> bouton(vueAlice, "+ Nouvelle enchère").fire()); // ouvre la boîte (bloquante)
            attendre(10, () -> dialogue() != null);
            pause(800);
            DialogPane d = lire(this::dialogue);
            List<TextField> champs = lire(() -> d.lookupAll(".text-field").stream().map(n -> (TextField) n).toList());
            ecrireLentement(champs.get(0), "Vélo de route");
            surFx(() -> ((TextArea) d.lookup(".text-area")).setText("Cadre aluminium, taille M, très bon état."));
            pause(500);
            ecrireLentement(champs.get(1), "300");
            ecrireLentement(champs.get(2), "10");
            surFx(() -> ((ComboBox<?>) d.lookup(".combo-box")).getSelectionModel().select(1)); // 1 minute
            pause(1200);
            surFx(() -> ((ButtonBase) d.lookupButton(d.getButtonTypes().getFirst())).fire());
            attendre(10, () -> lire(() -> bob.encheres().lignes().stream()
                    .anyMatch(l -> l.getResume().titre().equals("Vélo de route"))));
            long velo = lire(() -> bob.encheres().lignes().stream()
                    .filter(l -> l.getResume().titre().equals("Vélo de route")).findFirst().orElseThrow().getId());
            legende("Le serveur publie l'événement sur le Topic JMS : le vélo apparaît instantanément chez bob, "
                    + "sans qu'il ait rien demandé.");
            pause(5000);

            // offre de bob
            surFx(() -> vueBob.selectionner(velo));
            pause(1500);
            legende("bob enchérit à 300 TND : réponse synchrone par RMI (offre acceptée), "
                    + "et le prix change en direct chez alice.");
            offre(vueBob, "300");
            pause(5000);

            // refus
            carol.placerOffre(velo, new BigDecimal("320"));
            legende("carol, un troisième client, offre 320. bob tente 310 : l'offre est refusée, "
                    + "avec le minimum à respecter.");
            pause(2500);
            surFx(() -> {
                ((TextField) noeud(vueBob, ".zone-offre .text-field")).setText("310");
                bouton(vueBob, "Enchérir").fire();
            });
            pause(5000);

            // enchère automatique
            legende("bob active une enchère automatique : un maximum secret de 400 TND. "
                    + "Le serveur enchérit pour lui (330).");
            surFx(() -> ((TextField) noeud(vueBob, ".zone-auto .text-field")).setText("400"));
            pause(1500);
            surFx(() -> bouton(vueBob, "Activer").fire());
            pause(4500);
            carol.placerOffre(velo, new BigDecimal("350"));
            legende("carol offre 350 : le serveur répond aussitôt pour bob (360), dans la même opération, "
                    + "sous le verrou de l'enchère — deux offres simultanées ne peuvent pas se mélanger.");
            pause(8000);

            // notification privée
            carol.placerOffre(velo, new BigDecimal("450"));
            legende("carol offre 450, au-dessus du maximum de bob : bob reçoit une alerte privée "
                    + "par sa Queue JMS (elle l'attendrait même s'il était déconnecté).");
            pause(8000);

            // anti-sniping
            legende("Les dernières secondes de l'enchère…");
            LigneEnchere ligneBob = lire(() -> bob.encheres().lignes().stream()
                    .filter(l -> l.getId() == velo).findFirst().orElseThrow());
            attendre(60, () -> lire(() -> ligneBob.getResume().fin() - bob.horloge().maintenant()) < 6000);
            offre(vueBob, "460");
            legende("bob enchérit à moins de 10 s de la fin : l'enchère est prolongée (anti-sniping), "
                    + "pour laisser aux autres le temps de répondre.");
            attendre(30, () -> lire(() -> !ligneBob.getResume().ouverte()));
            legende("Clôture par le serveur : bob remporte le vélo, alice est prévenue de la vente.");
            pause(7000);

            // panne du broker
            surFx(() -> {
                vueAlice.selectionner(appareil);
                vueBob.selectionner(appareil);
            });
            legende("Tolérance aux pannes : on arrête brutalement le broker JMS.");
            pause(2500);
            arreterBroker();
            attendre(20, () -> lire(() -> jms(alice) != EtatConnexion.Statut.CONNECTE
                    && jms(bob) != EtatConnexion.Statut.CONNECTE));
            pause(1500);
            legende("Voyant JMS rouge, mais les enchères continuent par RMI : l'offre de bob est acceptée.");
            offre(vueBob, "100");
            pause(4000);
            legende("Le broker redémarre : les clients se reconnectent seuls, et alice reçoit le nouveau prix.");
            demarrerBroker();
            attendre(60, () -> lire(() -> jms(alice) == EtatConnexion.Statut.CONNECTE
                    && jms(bob) == EtatConnexion.Statut.CONNECTE));
            attendre(20, () -> lire(() -> alice.encheres().lignes().stream()
                    .anyMatch(l -> l.getId() == appareil && "bob".equals(l.getResume().meneur()))));
            pause(4000);

            // ---------------------------------------------------------------- fin
            surFx(() -> cadre.setCenter(diapositiveFin()));
            legende("Merci de votre attention.");
            pause(9000);
        } catch (Throwable e) {
            e.printStackTrace();
        } finally {
            arreterEnregistrement();
            try {
                surFx(() -> {
                    alice.close();
                    bob.close();
                });
            } catch (Exception ignoree) {
                // fermeture au mieux
            }
            Platform.exit();
            System.exit(0);
        }
    }

    // ------------------------------------------------------------------ écrans

    private Parent diapositiveTitre() {
        Label titre = texte("LiveBid", 72, "800");
        Label sousTitre = texte("Plateforme d'enchères en temps réel, répartie", 30, "600");
        Label techno = texte("Java · RMI · JMS (ActiveMQ) · JNDI · JavaFX", 24, "400");
        Label noms = texte("Fattoum Mohamed Khalil  ·  Sammoudi Ameni", 24, "600");
        Label groupe = texte("LSI3 1.2 — Faculté des Sciences de Sfax — 2026-2027", 20, "400");
        VBox boite = new VBox(18, titre, sousTitre, techno, new Region(), noms, groupe);
        ((Region) boite.getChildren().get(3)).setMinHeight(30);
        boite.setAlignment(Pos.CENTER);
        return fondSombre(boite);
    }

    private Parent diapositiveArchitecture() {
        Label titre = texte("Architecture", 40, "800");
        HBox schema = new HBox(0,
                boite("Clients JavaFX", "alice, bob, carol…\nune fenêtre par utilisateur"),
                fleche("RMI  →", "connecter · créer · enchérir\nréponse ou refus immédiat"),
                boite("Serveur LiveBid", "registre RMI :1099\nrègles + un verrou par enchère"),
                fleche("JMS  →", "publier"),
                boite("Broker ActiveMQ", "port 61616\nTopic + Queues"));
        schema.setAlignment(Pos.CENTER);
        Label retour = texte("←  JMS vers les clients :  Topic = prix en direct pour tous   ·   "
                + "Queue privée = surenchéri, gagné, vendu", 22, "600");
        VBox points = new VBox(12,
                puce("RMI : les commandes qui attendent une réponse (offre acceptée, ou refusée et pourquoi)."),
                puce("JMS Topic : diffusion à tous les clients ; JMS Queue : notifications privées, persistantes."),
                puce("JNDI : la fabrique de connexions et les destinations sont trouvées par leur nom (jndi.properties)."),
                puce("Concurrence : chaque offre est vérifiée et appliquée en une seule étape, sous le verrou de son enchère."));
        points.setMaxWidth(1250);
        VBox contenu = new VBox(38, titre, schema, retour, points);
        contenu.setAlignment(Pos.CENTER);
        return fondSombre(contenu);
    }

    private Parent ecranDemo() {
        HBox deux = new HBox(10, colonne("alice — vendeuse", vueAlice), colonne("bob — enchérisseur", vueBob));
        deux.setStyle("-fx-background-color: #0f172a;");
        deux.setPadding(new Insets(10, 10, 0, 10));
        return deux;
    }

    private Parent diapositiveFin() {
        VBox contenu = new VBox(22,
                texte("LiveBid", 56, "800"),
                texte("Code, documentation et 251 tests automatiques :", 26, "400"),
                texte("github.com/SiKhalil/livebid", 34, "700"),
                new Region(),
                texte("Fattoum Mohamed Khalil  ·  Sammoudi Ameni — LSI3 1.2", 24, "600"));
        ((Region) contenu.getChildren().get(3)).setMinHeight(20);
        contenu.setAlignment(Pos.CENTER);
        return fondSombre(contenu);
    }

    private static VBox colonne(String nom, VuePrincipale vue) {
        Label etiquette = new Label(nom);
        etiquette.setStyle("-fx-text-fill: white; -fx-font-size: 17px; -fx-font-weight: 700; -fx-padding: 0 0 6 4;");
        VBox colonne = new VBox(etiquette, vue);
        VBox.setVgrow(vue, Priority.ALWAYS);
        HBox.setHgrow(colonne, Priority.ALWAYS);
        colonne.setPrefWidth(0);
        return colonne;
    }

    private static StackPane fondSombre(Node contenu) {
        StackPane fond = new StackPane(contenu);
        fond.setStyle("-fx-background-color: linear-gradient(to bottom right, #0f172a, #1e3a8a);");
        return fond;
    }

    private static Label texte(String s, int taille, String graisse) {
        Label l = new Label(s);
        l.setWrapText(true);
        l.setStyle("-fx-text-fill: white; -fx-font-size: " + taille + "px; -fx-font-weight: " + graisse + ";");
        return l;
    }

    private static VBox boite(String titre, String detail) {
        Label t = new Label(titre);
        t.setStyle("-fx-font-size: 24px; -fx-font-weight: 800; -fx-text-fill: #0f172a;");
        Label d = new Label(detail);
        d.setStyle("-fx-font-size: 17px; -fx-text-fill: #334155;");
        d.setWrapText(true);
        VBox b = new VBox(8, t, d);
        b.setAlignment(Pos.CENTER);
        b.setPadding(new Insets(22));
        b.setMinWidth(290);
        b.setStyle("-fx-background-color: white; -fx-background-radius: 14;");
        return b;
    }

    private static VBox fleche(String titre, String detail) {
        Label t = texte(titre, 26, "800");
        t.setStyle(t.getStyle() + "-fx-text-fill: #93c5fd;");
        Label d = texte(detail, 16, "400");
        d.setStyle(d.getStyle() + "-fx-text-alignment: center;");
        VBox f = new VBox(6, t, d);
        f.setAlignment(Pos.CENTER);
        f.setMinWidth(230);
        return f;
    }

    private static Label puce(String s) {
        return texte("•  " + s, 21, "400");
    }

    // ------------------------------------------------------------------ actions

    private static void connecter(ServicesClient services, String pseudo) throws InterruptedException {
        CountDownLatch fait = new CountDownLatch(1);
        Platform.runLater(() -> services.connecter("localhost", pseudo, fait::countDown,
                m -> System.err.println("Connexion impossible : " + m)));
        if (!fait.await(30, TimeUnit.SECONDS)) {
            throw new IllegalStateException("connexion de " + pseudo + " trop longue");
        }
    }

    private void offre(VuePrincipale vue, String montant) throws InterruptedException {
        surFx(() -> ((TextField) noeud(vue, ".zone-offre .text-field")).setText(montant));
        pause(900);
        surFx(() -> bouton(vue, "Enchérir").fire());
    }

    private static void ecrireLentement(TextField champ, String texte) throws InterruptedException {
        for (int i = 1; i <= texte.length(); i++) {
            String debut = texte.substring(0, i);
            surFx(() -> champ.setText(debut));
            pause(90);
        }
        pause(300);
    }

    private void legende(String texte) throws InterruptedException {
        surFx(() -> legende.setText(texte));
    }

    private static EtatConnexion.Statut jms(ServicesClient s) {
        return s.etat().jmsProperty().get();
    }

    private static void arreterBroker() throws IOException, InterruptedException {
        new ProcessBuilder("powershell", "-NoProfile", "-Command",
                "Get-NetTCPConnection -LocalPort 61616 -State Listen | Select-Object -First 1 | "
                        + "ForEach-Object { Stop-Process -Id $_.OwningProcess -Force }")
                .redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start().waitFor();
    }

    private static void demarrerBroker() throws IOException {
        new ProcessBuilder("cmd", "/c", "bin\\activemq.bat", "start").directory(activeMq)
                .redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
    }

    private void demarrerEnregistrement() throws IOException {
        var ecran = Screen.getPrimary();
        int l = (int) Math.round(ecran.getBounds().getWidth() * ecran.getOutputScaleX()) / 2 * 2;
        int h = (int) Math.round(ecran.getBounds().getHeight() * ecran.getOutputScaleY()) / 2 * 2;
        List<String> commande = new ArrayList<>(List.of(ffmpeg, "-y", "-hide_banner", "-loglevel", "error",
                "-f", "gdigrab", "-framerate", "25", "-draw_mouse", "0", "-offset_x", "0", "-offset_y", "0",
                "-video_size", l + "x" + h, "-i", "desktop",
                "-c:v", "libx264", "-preset", "ultrafast", "-crf", "18", "-pix_fmt", "yuv420p", sortie.getPath()));
        enregistreur = new ProcessBuilder(commande).redirectErrorStream(true)
                .redirectOutput(ProcessBuilder.Redirect.INHERIT).start();
        System.out.println("ENREGISTREMENT " + System.currentTimeMillis());
    }

    private void arreterEnregistrement() {
        if (enregistreur == null) {
            return;
        }
        try (OutputStream entree = enregistreur.getOutputStream()) {
            entree.write("q".getBytes(StandardCharsets.US_ASCII));
            entree.flush();
        } catch (IOException e) {
            enregistreur.destroy();
        }
        try {
            enregistreur.waitFor(20, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    // ------------------------------------------------------------------ lecture de l'écran

    private DialogPane dialogue() {
        return Window.getWindows().stream().filter(w -> w != fenetre && w.isShowing() && w.getScene() != null
                        && w.getScene().getRoot() instanceof DialogPane)
                .map(w -> (DialogPane) w.getScene().getRoot()).findFirst().orElse(null);
    }

    private static Node noeud(Parent racine, String selecteur) {
        return Objects.requireNonNull(racine.lookup(selecteur), selecteur);
    }

    private static ButtonBase bouton(Parent racine, String texte) {
        return tous(racine).stream().filter(n -> n instanceof ButtonBase b && texte.equals(b.getText()))
                .map(n -> (ButtonBase) n).findFirst()
                .orElseThrow(() -> new IllegalStateException("bouton introuvable : " + texte));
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

    // ------------------------------------------------------------------ outils

    private static <T> T lire(Supplier<T> surFx) throws InterruptedException {
        Object[] resultat = new Object[1];
        surFx(() -> resultat[0] = surFx.get());
        @SuppressWarnings("unchecked")
        T valeur = (T) resultat[0];
        return valeur;
    }

    @FunctionalInterface
    private interface Condition {
        boolean verifiee() throws InterruptedException;
    }

    private static void attendre(int secondes, Condition condition) throws InterruptedException {
        long limite = System.currentTimeMillis() + secondes * 1000L;
        while (!condition.verifiee()) {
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

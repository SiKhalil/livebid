package tn.fss.livebid.client.outils;

import java.awt.image.BufferedImage;
import java.io.File;
import java.math.BigDecimal;
import java.util.Objects;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import javax.imageio.ImageIO;

import javafx.application.Application;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.image.PixelReader;
import javafx.scene.image.WritableImage;
import javafx.stage.Stage;

import tn.fss.livebid.client.distant.PasserelleRmi;
import tn.fss.livebid.client.ihm.DialogueNouvelleEnchere;
import tn.fss.livebid.client.ihm.VueConnexion;
import tn.fss.livebid.client.ihm.VuePrincipale;
import tn.fss.livebid.client.service.ServicesClient;
import tn.fss.livebid.commun.dto.DemandeNouvelleEnchere;

/**
 * Outil de DÉVELOPPEMENT (sources de test, jamais livré) : joue un scénario contre un vrai
 * serveur et enregistre des captures PNG des écrans, pour vérifier la mise en page.
 *
 * <p>Prérequis : broker et serveur démarrés. Usage : {@code OutilCaptures <dossier de sortie>}.</p>
 */
public final class OutilCaptures extends Application {

    private static File dossier;

    /** Lanceur séparé : la classe du main ne doit pas hériter d'Application (JavaFX sur le classpath). */
    public static final class Lanceur {
        private Lanceur() {
        }

        public static void main(String[] args) {
            dossier = new File(args[0]);
            dossier.mkdirs();
            Application.launch(OutilCaptures.class, args);
        }
    }

    @Override
    public void start(Stage fenetre) throws Exception {
        // Données de démonstration, créées par d'autres utilisateurs (RMI direct, hors IHM)
        PasserelleRmi sami = new PasserelleRmi("localhost", 1099);
        PasserelleRmi bob = new PasserelleRmi("localhost", 1099);
        PasserelleRmi carol = new PasserelleRmi("localhost", 1099);
        sami.connecter("sami");
        bob.connecter("bob");
        carol.connecter("carol");
        long photo = sami.creerEnchere(new DemandeNouvelleEnchere("Appareil photo vintage",
                "Argentique 35 mm des années 70, objectif 50 mm, très bon état.",
                new BigDecimal("100"), new BigDecimal("5"), new BigDecimal("150"), 300)).resume().id();
        long velo = sami.creerEnchere(new DemandeNouvelleEnchere("Vélo de route", "Cadre aluminium, taille M.",
                new BigDecimal("300"), new BigDecimal("10"), null, 120)).resume().id();
        sami.creerEnchere(new DemandeNouvelleEnchere("Montre ancienne", "", new BigDecimal("50"),
                new BigDecimal("5"), null, 600));
        bob.placerOffre(photo, new BigDecimal("100"));
        carol.placerOffre(photo, new BigDecimal("110"));
        bob.placerOffre(photo, new BigDecimal("120"));
        carol.placerOffre(velo, new BigDecimal("300"));

        ServicesClient services = new ServicesClient();
        Scene scene = new Scene(new VueConnexion(services, () -> { }, null), 1180, 740);
        scene.getStylesheets().add(Objects.requireNonNull(
                getClass().getResource("/tn/fss/livebid/client/ihm/livebid.css")).toExternalForm());
        fenetre.setScene(scene);
        fenetre.setTitle("LiveBid — capture");
        fenetre.show();

        new Thread(() -> {
            try {
                pause(800);
                capturer(scene, "1-connexion.png");

                CountDownLatch connecte = new CountDownLatch(1);
                Platform.runLater(() -> services.connecter("localhost", "alice", connecte::countDown,
                        message -> System.err.println("Connexion impossible : " + message)));
                if (!connecte.await(20, TimeUnit.SECONDS)) {
                    throw new IllegalStateException("connexion trop longue");
                }
                VuePrincipale[] principale = new VuePrincipale[1];
                surFx(() -> {
                    principale[0] = new VuePrincipale(services);
                    scene.setRoot(principale[0]);
                    principale[0].selectionner(photo);
                });
                pause(1500);
                CountDownLatch offre = new CountDownLatch(1);
                Platform.runLater(() -> services.placerOffre(photo, new BigDecimal("125"),
                        r -> offre.countDown(), e -> { System.err.println(e); offre.countDown(); }));
                offre.await(10, TimeUnit.SECONDS);
                pause(1200);
                capturer(scene, "2-principale-en-tete.png");

                bob.placerOffre(photo, new BigDecimal("140")); // alice est surenchérie → toast
                pause(1500);
                capturer(scene, "3-surencherie-toast.png");

                surFx(() -> scene.getRoot().lookupAll(".bouton-alertes").forEach(n ->
                        ((javafx.scene.control.ToggleButton) n).setSelected(true)));
                pause(800);
                capturer(scene, "4-alertes.png");

                // Alice vend une lampe (30 s) ; bob enchérit à la dernière seconde → anti-sniping
                surFx(() -> scene.getRoot().lookupAll(".bouton-alertes").forEach(n ->
                        ((javafx.scene.control.ToggleButton) n).setSelected(false)));
                long[] lampe = new long[1];
                CountDownLatch creee = new CountDownLatch(1);
                Platform.runLater(() -> services.creerEnchere(new DemandeNouvelleEnchere("Lampe ancienne",
                                "Laiton, années 50.", new BigDecimal("40"), new BigDecimal("5"), null, 30),
                        d -> {
                            lampe[0] = d.resume().id();
                            principale[0].selectionner(lampe[0]);
                            creee.countDown();
                        }, e -> creee.countDown()));
                creee.await(10, TimeUnit.SECONDS);
                pause(1000);
                bob.placerOffre(lampe[0], new BigDecimal("40"));
                pause(22_500);                                   // il reste ~6 s
                carol.placerOffre(lampe[0], new BigDecimal("55")); // → prolongation
                pause(1500);
                capturer(scene, "6-anti-sniping.png");
                pause(11_000);                                   // clôture
                capturer(scene, "7-vendue.png");

                // Enchère automatique : bob fixe un maximum secret de 450 sur le vélo (carol mène à 300)
                bob.definirEnchereAuto(velo, new BigDecimal("450"));
                surFx(() -> principale[0].selectionner(velo));
                pause(1500);
                // alice enchérit 320 À LA MAIN, via les vrais contrôles de l'écran → aussitôt dépassée
                surFx(() -> {
                    javafx.scene.control.TextField champ = (javafx.scene.control.TextField)
                            scene.getRoot().lookupAll(".zone-offre .text-field").iterator().next();
                    champ.setText("320");
                    scene.getRoot().lookupAll(".zone-offre .bouton-principal").forEach(b ->
                            ((javafx.scene.control.Button) b).fire());
                });
                pause(1500);
                capturer(scene, "8-auto-depassee.png");
                // alice active à son tour une enchère automatique à 500 → duel gagné à 460
                surFx(() -> {
                    var champs = new java.util.ArrayList<>(scene.getRoot().lookupAll(".zone-auto .text-field"));
                    ((javafx.scene.control.TextField) champs.getFirst()).setText("500");
                    scene.getRoot().lookupAll(".zone-auto .button").forEach(b ->
                            ((javafx.scene.control.Button) b).fire());
                });
                pause(1500);
                capturer(scene, "9-auto-active.png");

                surFx(() -> {
                    DialogueNouvelleEnchere dialogue = new DialogueNouvelleEnchere(fenetre);
                    dialogue.getDialogPane().getStylesheets().addAll(scene.getStylesheets());
                    dialogue.show();
                });
                pause(1000);
                surFx(() -> javafx.stage.Window.getWindows().stream()
                        .filter(w -> w != fenetre && w.getScene() != null).findFirst()
                        .ifPresent(w -> enregistrer(w.getScene().snapshot(null), "5-nouvelle-enchere.png")));

                sami.close();
                bob.close();
                carol.close();
                surFx(services::close);
            } catch (Exception e) {
                e.printStackTrace();
            } finally {
                Platform.exit();
                System.exit(0);
            }
        }, "scenario-captures").start();
    }

    private static void capturer(Scene scene, String nom) throws InterruptedException {
        surFx(() -> enregistrer(scene.snapshot(null), nom));
    }

    private static void enregistrer(WritableImage image, String nom) {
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
            System.out.println("Capture : " + nom);
        } catch (Exception e) {
            throw new IllegalStateException(e);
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
        fait.await(10, TimeUnit.SECONDS);
    }

    private static void pause(long ms) throws InterruptedException {
        Thread.sleep(ms);
    }
}

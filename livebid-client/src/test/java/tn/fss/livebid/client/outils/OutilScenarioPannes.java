package tn.fss.livebid.client.outils;

import java.awt.image.BufferedImage;
import java.io.File;
import java.math.BigDecimal;
import java.net.Socket;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;

import javax.imageio.ImageIO;

import javafx.application.Application;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.image.PixelReader;
import javafx.scene.image.WritableImage;
import javafx.stage.Stage;

import tn.fss.livebid.client.distant.PasserelleRmi;
import tn.fss.livebid.client.etat.EtatConnexion.Statut;
import tn.fss.livebid.client.ihm.VueConnexion;
import tn.fss.livebid.client.ihm.VuePrincipale;
import tn.fss.livebid.client.service.ServicesClient;
import tn.fss.livebid.commun.dto.DemandeNouvelleEnchere;

/**
 * Outil de DÉVELOPPEMENT (sources de test) : vérifie le comportement de l'IHM pendant des
 * pannes réelles. Il lance lui-même le serveur et le broker comme processus séparés, les
 * arrête brutalement, les relance, et capture l'écran à chaque étape.
 *
 * <p>Usage : {@code OutilScenarioPannes$Lanceur <sortie> <fichier classpath serveur> <dossier ActiveMQ>}.</p>
 */
public final class OutilScenarioPannes extends Application {

    private static File sortie;
    private static String classpathServeur;
    private static Path activeMq;

    private Process serveur;
    private Process broker;

    /** Lanceur séparé : la classe du main ne doit pas hériter d'Application. */
    public static final class Lanceur {
        private Lanceur() {
        }

        public static void main(String[] args) throws Exception {
            sortie = new File(args[0]);
            sortie.mkdirs();
            classpathServeur = Files.readString(Path.of(args[1])).trim();
            activeMq = Path.of(args[2]);
            Application.launch(OutilScenarioPannes.class, args);
        }
    }

    @Override
    public void start(Stage fenetre) {
        ServicesClient services = new ServicesClient();
        Scene scene = new Scene(new VueConnexion(services, () -> { }, null), 1180, 740);
        scene.getStylesheets().add(Objects.requireNonNull(
                getClass().getResource("/tn/fss/livebid/client/ihm/livebid.css")).toExternalForm());
        AtomicBoolean sessionPerdue = new AtomicBoolean();
        services.setSurSessionPerdue(message -> {
            sessionPerdue.set(true);
            scene.setRoot(new VueConnexion(services, () -> { }, message));
        });
        fenetre.setScene(scene);
        fenetre.setTitle("LiveBid — scénario de pannes");
        fenetre.show();

        new Thread(() -> {
            try {
                journal("1. Serveur démarré SANS broker");
                demarrerServeur();

                CountDownLatch connecte = new CountDownLatch(1);
                Platform.runLater(() -> services.connecter("localhost", "alice", connecte::countDown,
                        m -> journal("connexion impossible : " + m)));
                connecte.await(30, TimeUnit.SECONDS);
                PasserelleRmi sami = new PasserelleRmi("localhost", 1099);
                sami.connecter("sami");
                long id = sami.creerEnchere(new DemandeNouvelleEnchere("Guitare acoustique", "Avec housse.",
                        new BigDecimal("200"), new BigDecimal("10"), null, 600)).resume().id();
                VuePrincipale[] vue = new VuePrincipale[1];
                surFx(() -> {
                    vue[0] = new VuePrincipale(services);
                    scene.setRoot(vue[0]);
                });
                Platform.runLater(services::resynchroniser);
                Thread.sleep(1500);
                surFx(() -> vue[0].selectionner(id));
                Thread.sleep(800);
                journal("   JMS = " + lire(() -> services.etat().jmsProperty().get() == Statut.DECONNECTE));
                capturer(scene, "p1-broker-absent.png");

                journal("2. Démarrage du broker : le client doit se réabonner seul (≤ 10 s)");
                demarrerBroker();
                attendre("JMS reconnecté", 30, () -> lire(() -> services.etat().jmsProperty().get() == Statut.CONNECTE));
                Thread.sleep(6000); // le serveur, lui, réessaie toutes les 5 s
                PasserelleRmi bob = new PasserelleRmi("localhost", 1099);
                bob.connecter("bob");
                bob.placerOffre(id, new BigDecimal("200"));   // doit arriver EN DIRECT chez alice
                Thread.sleep(1500);
                capturer(scene, "p2-direct-retabli.png");

                journal("3. Arrêt BRUTAL du serveur : détection par le signe de vie (≤ 10 s)");
                serveur.destroyForcibly().waitFor();
                attendre("RMI injoignable", 30, () -> lire(() -> services.etat().rmiProperty().get() == Statut.DECONNECTE));
                Thread.sleep(800);
                capturer(scene, "p3-serveur-injoignable.png");

                journal("4. Redémarrage du serveur (état perdu) : retour à l'écran de connexion");
                demarrerServeur();
                attendre("session perdue", 40, sessionPerdue::get);
                Thread.sleep(800);
                capturer(scene, "p4-session-perdue.png");

                sami.close();
                surFx(services::close);
                journal("Scénario terminé.");
            } catch (Exception e) {
                e.printStackTrace();
            } finally {
                arreterTout();
                Platform.exit();
                System.exit(0);
            }
        }, "scenario-pannes").start();
    }

    // ------------------------------------------------------------ processus

    private void demarrerServeur() throws Exception {
        serveur = new ProcessBuilder("java", "-cp", classpathServeur, "tn.fss.livebid.serveur.ServeurLiveBid")
                .redirectErrorStream(true)
                .redirectOutput(new File(sortie, "serveur.log"))
                .start();
        attendre("serveur à l'écoute", 30, () -> portOuvert(1099));
    }

    private void demarrerBroker() throws Exception {
        broker = new ProcessBuilder("cmd", "/c", activeMq.resolve("bin").resolve("activemq.bat").toString(), "start")
                .directory(activeMq.toFile())
                .redirectErrorStream(true)
                .redirectOutput(new File(sortie, "broker.log"))
                .start();
        attendre("broker à l'écoute", 60, () -> portOuvert(61616));
    }

    private void arreterTout() {
        for (Process p : new Process[] {serveur, broker}) {
            if (p != null) {
                p.descendants().forEach(ProcessHandle::destroyForcibly);
                p.destroyForcibly();
            }
        }
    }

    private static boolean portOuvert(int port) {
        try {
            new Socket("localhost", port).close();
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    // ------------------------------------------------------------ outils

    private static void attendre(String quoi, int secondes, BooleanSupplier condition) throws InterruptedException {
        long limite = System.currentTimeMillis() + secondes * 1000L;
        long debut = System.currentTimeMillis();
        while (!condition.getAsBoolean()) {
            if (System.currentTimeMillis() > limite) {
                throw new IllegalStateException("Délai dépassé : " + quoi);
            }
            Thread.sleep(200);
        }
        journal("   ✓ " + quoi + " après " + (System.currentTimeMillis() - debut) / 1000.0 + " s");
    }

    private static boolean lire(BooleanSupplier surFx) {
        boolean[] resultat = new boolean[1];
        try {
            surFx(() -> resultat[0] = surFx.getAsBoolean());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        return resultat[0];
    }

    private static void journal(String texte) {
        System.out.println(texte);
    }

    private static void capturer(Scene scene, String nom) throws InterruptedException {
        surFx(() -> {
            WritableImage image = scene.snapshot(null);
            int l = (int) image.getWidth();
            int h = (int) image.getHeight();
            BufferedImage png = new BufferedImage(l, h, BufferedImage.TYPE_INT_ARGB);
            PixelReader pixels = image.getPixelReader();
            for (int y = 0; y < h; y++) {
                for (int x = 0; x < l; x++) {
                    png.setRGB(x, y, pixels.getArgb(x, y));
                }
            }
            try {
                ImageIO.write(png, "png", new File(sortie, nom));
                journal("   capture " + nom);
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        });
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
}

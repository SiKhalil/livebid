package tn.fss.livebid.client.outils;

import java.math.BigDecimal;
import java.util.Objects;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import javafx.application.Application;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.TextField;
import javafx.stage.Screen;
import javafx.stage.Stage;

import tn.fss.livebid.client.distant.PasserelleRmi;
import tn.fss.livebid.client.ihm.VueConnexion;
import tn.fss.livebid.client.ihm.VuePrincipale;
import tn.fss.livebid.client.service.ServicesClient;
import tn.fss.livebid.commun.dto.DemandeNouvelleEnchere;

/**
 * Outil de DÉVELOPPEMENT (sources de test) : côté « machine 1 » (Windows) du test sur deux
 * machines. « sami » (sans fenêtre) met un vélo aux enchères ; « alice » (vraie fenêtre JavaFX,
 * moitié gauche de l'écran) active une enchère automatique. L'autre machine (Ubuntu) enchérit à
 * la main et voit tout en direct.
 *
 * <p>Usage : {@code OutilTestDeuxMachines$Lanceur <adresse du serveur> <durée en secondes> <délai avant l'enchère automatique, en secondes>}.</p>
 */
public final class OutilTestDeuxMachines extends Application {

    private static String hote;
    private static int secondes;
    private static int delaiAuto;

    /** Lanceur séparé : la classe du main ne doit pas hériter d'Application. */
    public static final class Lanceur {
        private Lanceur() {
        }

        public static void main(String[] args) {
            hote = args[0];
            secondes = Integer.parseInt(args[1]);
            delaiAuto = Integer.parseInt(args[2]);
            Application.launch(OutilTestDeuxMachines.class, args);
        }
    }

    @Override
    public void start(Stage fenetre) throws Exception {
        PasserelleRmi sami = new PasserelleRmi(hote, 1099);
        sami.connecter("sami");
        long id = sami.creerEnchere(new DemandeNouvelleEnchere("Vélo de route (test deux machines)",
                "Mis en vente depuis Windows, enchères depuis Ubuntu.", new BigDecimal("200"),
                new BigDecimal("10"), null, secondes)).resume().id();

        ServicesClient services = new ServicesClient();
        Scene scene = new Scene(new VueConnexion(services, () -> { }, null, hote), 900, 740);
        scene.getStylesheets().add(Objects.requireNonNull(
                getClass().getResource("/tn/fss/livebid/client/ihm/livebid.css")).toExternalForm());
        var ecran = Screen.getPrimary().getVisualBounds();
        fenetre.setX(ecran.getMinX());
        fenetre.setY(ecran.getMinY());
        fenetre.setWidth(ecran.getWidth() / 2);
        fenetre.setHeight(ecran.getHeight());
        fenetre.setTitle("LiveBid — alice (Windows)");
        fenetre.setScene(scene);
        fenetre.show();

        new Thread(() -> {
            try {
                Thread.sleep(1500);
                CountDownLatch connecte = new CountDownLatch(1);
                Platform.runLater(() -> services.connecter(hote, "alice", connecte::countDown,
                        m -> System.err.println("Connexion impossible : " + m)));
                connecte.await(30, TimeUnit.SECONDS);
                VuePrincipale[] vue = new VuePrincipale[1];
                surFx(() -> {
                    vue[0] = new VuePrincipale(services);
                    scene.setRoot(vue[0]);
                    fenetre.setTitle("LiveBid — alice (Windows)");
                });
                Thread.sleep(1500);
                surFx(() -> vue[0].selectionner(id));
                System.out.println("PRÊT : enchère n°" + id + " ; enchère automatique d'alice dans " + delaiAuto + " s.");
                Thread.sleep(delaiAuto * 1000L);
                // alice active une enchère automatique (maximum secret 300) via la zone de l'écran
                surFx(() -> {
                    ((TextField) scene.getRoot().lookupAll(".zone-auto .text-field").iterator().next()).setText("300");
                    scene.getRoot().lookupAll(".zone-auto .button").forEach(b -> ((Button) b).fire());
                });
                System.out.println("AUTO : alice automatique jusqu'à 300.");
                Thread.sleep(secondes * 1000L + 10_000L); // jusqu'après la clôture
                sami.close();
                surFx(services::close);
            } catch (Exception e) {
                e.printStackTrace();
            } finally {
                Platform.exit();
                System.exit(0);
            }
        }, "test-deux-machines").start();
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

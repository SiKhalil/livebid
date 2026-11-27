package tn.fss.livebid.client.outils;

import java.math.BigDecimal;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import javafx.application.Application;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.TextField;
import javafx.stage.Screen;
import javafx.stage.Stage;

import tn.fss.livebid.client.etat.LigneEnchere;
import tn.fss.livebid.client.ihm.VueConnexion;
import tn.fss.livebid.client.ihm.VuePrincipale;
import tn.fss.livebid.client.service.ServicesClient;

/**
 * Outil de DÉVELOPPEMENT : côté « machine 2 » (Ubuntu) du test sur deux machines. « bob » se
 * connecte au serveur distant, ouvre l'enchère « (test deux machines) », attend que l'enchère
 * automatique d'alice (sur l'autre machine) soit active, puis enchérit avec les vrais contrôles
 * de l'écran : 250 (aussitôt dépassé par l'automatique d'alice), puis 310 (au-dessus de son
 * maximum). Reste ouvert jusqu'à la clôture.
 *
 * <p>Usage : {@code OutilBobUbuntu$Lanceur <adresse du serveur>}.</p>
 */
public final class OutilBobUbuntu extends Application {

    private static String hote;

    /** Lanceur séparé : la classe du main ne doit pas hériter d'Application. */
    public static final class Lanceur {
        private Lanceur() {
        }

        public static void main(String[] args) {
            hote = args[0];
            Application.launch(OutilBobUbuntu.class, args);
        }
    }

    @Override
    public void start(Stage fenetre) {
        ServicesClient services = new ServicesClient();
        Scene scene = new Scene(new VueConnexion(services, () -> { }, null, hote), 960, 1000);
        scene.getStylesheets().add(Objects.requireNonNull(
                getClass().getResource("/tn/fss/livebid/client/ihm/livebid.css")).toExternalForm());
        var ecran = Screen.getPrimary().getVisualBounds();
        fenetre.setX(ecran.getMinX());
        fenetre.setY(ecran.getMinY());
        fenetre.setWidth(ecran.getWidth());
        fenetre.setHeight(ecran.getHeight());
        fenetre.setTitle("LiveBid — bob (Ubuntu)");
        fenetre.setScene(scene);
        fenetre.show();

        new Thread(() -> {
            try {
                Thread.sleep(1500);
                CountDownLatch connecte = new CountDownLatch(1);
                Platform.runLater(() -> services.connecter(hote, "bob", connecte::countDown,
                        m -> System.err.println("Connexion impossible : " + m)));
                connecte.await(30, TimeUnit.SECONDS);
                VuePrincipale[] vue = new VuePrincipale[1];
                surFx(() -> {
                    vue[0] = new VuePrincipale(services);
                    scene.setRoot(vue[0]);
                });
                Thread.sleep(1000);

                LigneEnchere[] cible = new LigneEnchere[1];
                attendre(60, () -> {
                    Optional<LigneEnchere> l = lire(() -> services.encheres().lignes().stream()
                            .filter(e -> e.getResume().ouverte() && e.getResume().titre().contains("deux machines"))
                            .max((a, b) -> Long.compare(a.getId(), b.getId())));
                    l.ifPresent(e -> cible[0] = e);
                    return l.isPresent();
                });
                surFx(() -> vue[0].selectionner(cible[0].getId()));
                System.out.println("bob : enchère n°" + cible[0].getId() + " ouverte, en attente d'alice…");

                // Attendre que l'enchère automatique d'alice (autre machine) ait pris la tête
                attendre(180, () -> lire(() -> Optional.ofNullable(cible[0].getResume().meneur())).isPresent());
                Thread.sleep(4000);
                encherir(scene, "250");   // aussitôt dépassé par l'automatique d'alice (max 300)
                Thread.sleep(7000);
                encherir(scene, "310");   // au-dessus du maximum d'alice : bob passe en tête
                attendre(300, () -> lire(() -> Optional.of(cible[0].getResume().ouverte()))
                        .map(ouverte -> !ouverte).orElse(false));
                Thread.sleep(8000);
                surFx(services::close);
            } catch (Exception e) {
                e.printStackTrace();
            } finally {
                Platform.exit();
                System.exit(0);
            }
        }, "bob-ubuntu").start();
    }

    private static void encherir(Scene scene, String montant) throws InterruptedException {
        surFx(() -> {
            ((TextField) scene.getRoot().lookupAll(".zone-offre .text-field").iterator().next()).setText(montant);
            scene.getRoot().lookupAll(".zone-offre .bouton-principal").forEach(b -> ((Button) b).fire());
        });
        System.out.println("bob : offre de " + new BigDecimal(montant) + " envoyée");
    }

    private static <T> T lire(java.util.function.Supplier<T> surFx) throws InterruptedException {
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
                throw new IllegalStateException("délai dépassé");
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
        fait.await(10, TimeUnit.SECONDS);
    }
}

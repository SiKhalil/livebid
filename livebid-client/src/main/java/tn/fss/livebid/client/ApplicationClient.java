package tn.fss.livebid.client;

import java.util.Objects;

import javafx.application.Application;
import javafx.scene.Scene;
import javafx.stage.Stage;

import tn.fss.livebid.client.ihm.VueConnexion;
import tn.fss.livebid.client.ihm.VuePrincipale;
import tn.fss.livebid.client.service.ServicesClient;

/**
 * Application JavaFX du client LiveBid (vendeurs ET enchérisseurs).
 *
 * <p>Une seule fenêtre ; on change son contenu : écran de connexion, puis fenêtre principale.
 * Si la session expire, retour à l'écran de connexion avec un message.</p>
 */
public class ApplicationClient extends Application {

    private ServicesClient services;
    private Scene scene;
    /** Adresse du serveur pré-remplie : premier argument de la ligne de commande, sinon localhost. */
    private String hoteParDefaut = "localhost";

    @Override
    public void start(Stage fenetre) {
        services = new ServicesClient();
        services.setSurSessionPerdue(this::afficherConnexion);
        if (!getParameters().getRaw().isEmpty()) {
            hoteParDefaut = getParameters().getRaw().getFirst();
        }

        scene = new Scene(new VueConnexion(services, this::afficherPrincipale, null, hoteParDefaut), 1180, 740);
        scene.getStylesheets().add(Objects.requireNonNull(
                getClass().getResource("/tn/fss/livebid/client/ihm/livebid.css")).toExternalForm());

        fenetre.setTitle("LiveBid — enchères en temps réel");
        fenetre.setMinWidth(900);
        fenetre.setMinHeight(600);
        fenetre.setScene(scene);
        fenetre.show();
    }

    private void afficherConnexion(String message) {
        scene.setRoot(new VueConnexion(services, this::afficherPrincipale, message, hoteParDefaut));
        ((Stage) scene.getWindow()).setTitle("LiveBid — enchères en temps réel");
    }

    private void afficherPrincipale() {
        scene.setRoot(new VuePrincipale(services));
        ((Stage) scene.getWindow()).setTitle("LiveBid — " + services.pseudo());
    }

    /** Fermeture de la fenêtre : déconnexion propre (RMI + JMS). */
    @Override
    public void stop() {
        if (services != null) {
            services.close();
        }
    }

    public static void main(String[] args) {
        launch(args);
    }
}

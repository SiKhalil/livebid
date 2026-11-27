package tn.fss.livebid.client;

import javafx.application.Application;
import javafx.geometry.Insets;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.layout.StackPane;
import javafx.stage.Stage;

/**
 * Application JavaFX du client LiveBid.
 *
 * <p>Pour l'instant, affiche seulement une fenêtre pour vérifier que JavaFX fonctionne.
 * Les écrans (connexion, marché, détail d'enchère) arrivent en phase 4. En attendant, le
 * client texte {@code ClientConsole} permet de tester RMI.</p>
 */
public class ApplicationClient extends Application {

    @Override
    public void start(Stage fenetre) {
        Label texte = new Label("LiveBid — client JavaFX (l'interface arrive en phase 4)");
        StackPane racine = new StackPane(texte);
        racine.setPadding(new Insets(24));
        fenetre.setTitle("LiveBid");
        fenetre.setScene(new Scene(racine, 520, 200));
        fenetre.show();
    }

    public static void main(String[] args) {
        launch(args);
    }
}

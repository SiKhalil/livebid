package tn.fss.livebid.client.ihm.composant;

import javafx.animation.FadeTransition;
import javafx.animation.PauseTransition;
import javafx.animation.SequentialTransition;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.layout.VBox;
import javafx.util.Duration;

/**
 * Petites notifications (« toasts ») empilées en bas à droite, qui disparaissent seules
 * après quelques secondes. Un clic les ferme tout de suite.
 */
public final class ZoneToasts extends VBox {

    /** Couleur du toast. */
    public enum Genre {
        INFO, SUCCES, AVERTISSEMENT, ERREUR
    }

    private static final int MAXIMUM = 4;

    public ZoneToasts() {
        super(8);
        setAlignment(Pos.BOTTOM_RIGHT);
        setPadding(new Insets(16, 16, 44, 16)); // au-dessus de la barre d'état
        setPickOnBounds(false);          // les clics passent à travers les zones vides
        setMaxWidth(USE_PREF_SIZE);
        setMaxHeight(USE_PREF_SIZE);
    }

    public void afficher(Genre genre, String titre, String texte) {
        Label lTitre = new Label(titre);
        lTitre.getStyleClass().add("toast-titre");
        Label lTexte = new Label(texte);
        lTexte.setWrapText(true);
        VBox toast = new VBox(2, lTitre, lTexte);
        toast.getStyleClass().addAll("toast", "toast-" + genre.name().toLowerCase());
        toast.setMaxWidth(340);
        toast.setPrefWidth(340);
        toast.setOnMouseClicked(e -> getChildren().remove(toast));

        if (getChildren().size() >= MAXIMUM) {
            getChildren().removeFirst();
        }
        getChildren().add(toast);

        FadeTransition disparition = new FadeTransition(Duration.millis(400), toast);
        disparition.setToValue(0);
        SequentialTransition vie = new SequentialTransition(new PauseTransition(Duration.seconds(6)), disparition);
        vie.setOnFinished(e -> getChildren().remove(toast));
        vie.play();
    }
}

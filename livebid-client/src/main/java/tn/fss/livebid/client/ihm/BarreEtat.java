package tn.fss.livebid.client.ihm;

import javafx.beans.binding.Bindings;
import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;

import tn.fss.livebid.client.etat.EtatConnexion;
import tn.fss.livebid.client.etat.HorlogeServeur;

/** Barre du bas : dernier message d'état (connexion, resynchronisation…) et heure du serveur. */
public final class BarreEtat extends HBox {

    public BarreEtat(EtatConnexion etat, HorlogeServeur horloge) {
        super(12);
        getStyleClass().add("barre-etat");
        setAlignment(Pos.CENTER_LEFT);

        Label message = new Label();
        message.textProperty().bind(etat.messageProperty());
        Region espace = new Region();
        HBox.setHgrow(espace, Priority.ALWAYS);
        Label heure = new Label();
        heure.textProperty().bind(Bindings.createStringBinding(
                () -> "Heure du serveur : " + Formats.heure(horloge.maintenant()), horloge.maintenantProperty()));
        getChildren().addAll(message, espace, heure);
    }
}

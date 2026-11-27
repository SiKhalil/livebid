package tn.fss.livebid.client.ihm;

import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import tn.fss.livebid.client.etat.MagasinNotifications;
import tn.fss.livebid.commun.evenement.NotificationUtilisateur;

/**
 * Historique des notifications privées reçues par JMS (Queue de l'utilisateur) :
 * surenchéri, gagné, vendu, invendu.
 */
public final class PanneauNotifications extends VBox {

    public PanneauNotifications(MagasinNotifications magasin) {
        super(8);
        getStyleClass().add("panneau-alertes");
        setPrefWidth(280);
        setMinWidth(280);

        Label titre = new Label("Alertes");
        titre.getStyleClass().add("titre-section");
        Button toutLu = new Button("Tout marquer comme lu");
        toutLu.setOnAction(e -> magasin.toutMarquerLu());
        Region espace = new Region();
        HBox.setHgrow(espace, Priority.ALWAYS);
        HBox entete = new HBox(8, titre, espace, toutLu);
        entete.setAlignment(Pos.CENTER_LEFT);

        ListView<NotificationUtilisateur> liste = new ListView<>(magasin.notifications());
        liste.setCellFactory(l -> new Cellule());
        Label vide = new Label("Aucune alerte pour l'instant.\nVos notifications privées\napparaîtront ici.");
        vide.getStyleClass().add("aide");
        liste.setPlaceholder(vide);
        VBox.setVgrow(liste, Priority.ALWAYS);

        getChildren().addAll(entete, liste);
    }

    private static final class Cellule extends ListCell<NotificationUtilisateur> {
        private final Label entete = new Label();
        private final Label message = new Label();
        private final VBox boite = new VBox(2, entete, message);

        Cellule() {
            entete.getStyleClass().add("aide");
            message.setWrapText(true);
            // Astuce JavaFX : une cellule de largeur préférée nulle prend la largeur de la liste,
            // et le texte revient à la ligne au lieu de faire apparaître une barre horizontale.
            setPrefWidth(0);
            message.maxWidthProperty().bind(widthProperty().subtract(30));
            setGraphic(null);
        }

        @Override
        protected void updateItem(NotificationUtilisateur n, boolean vide) {
            super.updateItem(n, vide);
            boite.getStyleClass().setAll("alerte");
            if (vide || n == null) {
                setGraphic(null);
                return;
            }
            entete.setText(Formats.heure(n.heureServeur()) + " · " + libelle(n));
            message.setText(n.message());
            boite.getStyleClass().add("alerte-" + n.type().name().toLowerCase().replace('_', '-'));
            setGraphic(boite);
        }

        private static String libelle(NotificationUtilisateur n) {
            return switch (n.type()) {
                case SURENCHERI -> "Surenchéri";
                case ENCHERE_GAGNEE -> "Enchère gagnée";
                case ENCHERE_VENDUE -> "Article vendu";
                case ENCHERE_INVENDUE -> "Article invendu";
            };
        }
    }
}

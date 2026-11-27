package tn.fss.livebid.client.ihm;

import java.math.BigDecimal;
import java.util.Optional;

import javafx.scene.Node;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.stage.Window;

import tn.fss.livebid.commun.dto.DemandeNouvelleEnchere;

/**
 * Formulaire de création d'une enchère.
 *
 * <p>Validation immédiate à chaque frappe : le premier problème est affiché en rouge et le
 * bouton « Créer » reste grisé tant que le formulaire est invalide. Le serveur revalide tout
 * (on ne fait jamais confiance au client).</p>
 */
public final class DialogueNouvelleEnchere extends Dialog<DemandeNouvelleEnchere> {

    /** Durées proposées (courtes, pour pouvoir faire une démonstration complète). */
    private record Duree(String libelle, long secondes) {
        @Override
        public String toString() {
            return libelle;
        }
    }

    private final TextField titre = new TextField();
    private final TextArea description = new TextArea();
    private final TextField prixDepart = new TextField();
    private final TextField pas = new TextField("5");
    private final TextField prixReserve = new TextField();
    private final ComboBox<Duree> duree = new ComboBox<>();
    private final Label probleme = new Label();

    public DialogueNouvelleEnchere(Window parent) {
        initOwner(parent);
        setTitle("Nouvelle enchère");
        setHeaderText("Mettre un article aux enchères");

        titre.setPromptText("ex. Appareil photo vintage");
        description.setPromptText("État, caractéristiques… (facultatif)");
        description.setPrefRowCount(3);
        description.setWrapText(true);
        prixDepart.setPromptText("ex. 100");
        prixReserve.setPromptText("facultatif — prix minimum secret");
        duree.getItems().addAll(new Duree("30 secondes", 30), new Duree("1 minute", 60), new Duree("2 minutes", 120),
                new Duree("5 minutes", 300), new Duree("15 minutes", 900), new Duree("1 heure", 3600));
        duree.getSelectionModel().select(2);
        probleme.getStyleClass().add("message-erreur");
        probleme.setWrapText(true);

        GridPane grille = new GridPane();
        grille.setHgap(10);
        grille.setVgap(8);
        grille.addRow(0, new Label("Titre *"), titre);
        grille.addRow(1, new Label("Description"), description);
        grille.addRow(2, new Label("Prix de départ (TND) *"), prixDepart);
        grille.addRow(3, new Label("Pas d'enchère (TND) *"), pas);
        grille.addRow(4, new Label("Prix de réserve (TND)"), prixReserve);
        grille.addRow(5, new Label("Durée *"), duree);
        grille.add(probleme, 0, 6, 2, 1);
        ColumnConstraints colonneLibelles = new ColumnConstraints();
        colonneLibelles.setMinWidth(Region.USE_PREF_SIZE);   // libellés jamais tronqués
        ColumnConstraints colonneChamps = new ColumnConstraints();
        colonneChamps.setHgrow(Priority.ALWAYS);
        colonneChamps.setMinWidth(280);
        grille.getColumnConstraints().addAll(colonneLibelles, colonneChamps);
        getDialogPane().setContent(grille);

        ButtonType creer = new ButtonType("Créer l'enchère", ButtonBar.ButtonData.OK_DONE);
        getDialogPane().getButtonTypes().addAll(creer, new ButtonType("Annuler", ButtonBar.ButtonData.CANCEL_CLOSE));
        Node boutonCreer = getDialogPane().lookupButton(creer);

        Runnable valider = () -> {
            Optional<String> erreur = premierProbleme();
            probleme.setText(erreur.orElse(""));
            boutonCreer.setDisable(erreur.isPresent());
        };
        for (TextField champ : new TextField[] {titre, prixDepart, pas, prixReserve}) {
            champ.textProperty().addListener((obs, avant, apres) -> valider.run());
        }
        description.textProperty().addListener((obs, avant, apres) -> valider.run());
        valider.run();
        probleme.setText(""); // pas de message rouge avant la première saisie

        setResultConverter(bouton -> bouton == creer ? construire() : null);
        javafx.application.Platform.runLater(titre::requestFocus);
    }

    private Optional<String> premierProbleme() {
        if (titre.getText().isBlank()) {
            return Optional.of("Le titre est obligatoire.");
        }
        if (titre.getText().strip().length() > 60) {
            return Optional.of("Le titre dépasse 60 caractères.");
        }
        if (description.getText().length() > 500) {
            return Optional.of("La description dépasse 500 caractères.");
        }
        BigDecimal depart = montant(prixDepart);
        if (depart == null) {
            return Optional.of("Prix de départ : nombre strictement positif, 3 décimales au plus.");
        }
        if (montant(pas) == null) {
            return Optional.of("Pas d'enchère : nombre strictement positif, 3 décimales au plus.");
        }
        if (!prixReserve.getText().isBlank()) {
            BigDecimal reserve = montant(prixReserve);
            if (reserve == null) {
                return Optional.of("Prix de réserve : nombre strictement positif (ou laisser vide).");
            }
            if (reserve.compareTo(depart) < 0) {
                return Optional.of("Le prix de réserve doit être au moins égal au prix de départ.");
            }
        }
        return Optional.empty();
    }

    /** Montant valide (> 0, 3 décimales max.) ou {@code null}. */
    private static BigDecimal montant(TextField champ) {
        try {
            BigDecimal valeur = Formats.lireMontant(champ.getText());
            boolean valide = valeur.signum() > 0 && Math.max(0, valeur.stripTrailingZeros().scale()) <= 3;
            return valide ? valeur : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private DemandeNouvelleEnchere construire() {
        return new DemandeNouvelleEnchere(titre.getText().strip(), description.getText().strip(),
                montant(prixDepart), montant(pas),
                prixReserve.getText().isBlank() ? null : montant(prixReserve),
                duree.getValue().secondes());
    }
}

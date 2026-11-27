package tn.fss.livebid.client.ihm.composant;

import javafx.beans.value.ObservableValue;
import javafx.css.PseudoClass;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.shape.Circle;

import tn.fss.livebid.client.etat.EtatConnexion.Statut;

/** Voyant de connexion (pastille verte / orange / rouge + libellé), relié à un {@link Statut}. */
public final class Voyant extends HBox {

    private static final PseudoClass CONNECTE = PseudoClass.getPseudoClass("connecte");
    private static final PseudoClass EN_COURS = PseudoClass.getPseudoClass("en-cours");
    private static final PseudoClass DECONNECTE = PseudoClass.getPseudoClass("deconnecte");

    private final Circle pastille = new Circle(5);
    private final Tooltip infobulle = new Tooltip();

    public Voyant(String libelle, String role, ObservableValue<Statut> statut) {
        super(6);
        getStyleClass().add("voyant");
        pastille.getStyleClass().add("pastille");
        getChildren().addAll(pastille, new Label(libelle));
        Tooltip.install(this, infobulle);
        statut.addListener((obs, avant, apres) -> afficher(apres, libelle, role));
        afficher(statut.getValue(), libelle, role);
    }

    private void afficher(Statut statut, String libelle, String role) {
        pastille.pseudoClassStateChanged(CONNECTE, statut == Statut.CONNECTE);
        pastille.pseudoClassStateChanged(EN_COURS, statut == Statut.EN_COURS);
        pastille.pseudoClassStateChanged(DECONNECTE, statut == Statut.DECONNECTE);
        String etat = switch (statut) {
            case CONNECTE -> "connecté";
            case EN_COURS -> "connexion en cours…";
            case DECONNECTE -> "déconnecté";
        };
        infobulle.setText(libelle + " (" + role + ") : " + etat);
    }
}

package tn.fss.livebid.client.ihm;

import java.util.Comparator;
import java.util.Locale;

import javafx.beans.InvalidationListener;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.collections.transformation.FilteredList;
import javafx.collections.transformation.SortedList;
import javafx.css.PseudoClass;
import javafx.geometry.Pos;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import tn.fss.livebid.client.etat.LigneEnchere;
import tn.fss.livebid.client.service.ServicesClient;
import tn.fss.livebid.commun.dto.ResumeEnchere;

/**
 * Liste du marché : toutes les enchères, en direct.
 *
 * <p>Elle n'interroge jamais le serveur : elle affiche le {@code MagasinEncheres}, que les
 * événements JMS tiennent à jour. Filtrage et tri sont automatiques grâce à
 * {@link FilteredList} et {@link SortedList}.</p>
 */
public final class VueMarche extends VBox {

    private static final PseudoClass URGENT = PseudoClass.getPseudoClass("urgent");
    private static final PseudoClass TERMINEE = PseudoClass.getPseudoClass("terminee");

    private enum Filtre {
        TOUTES("Toutes"), OUVERTES("Ouvertes"), MES_VENTES("Mes ventes"), EN_TETE("En tête");

        final String libelle;

        Filtre(String libelle) {
            this.libelle = libelle;
        }
    }

    private final ServicesClient services;
    private final ListView<LigneEnchere> liste = new ListView<>();
    private final FilteredList<LigneEnchere> filtrees;
    private final TextField recherche = new TextField();
    private Filtre filtre = Filtre.TOUTES;

    public VueMarche(ServicesClient services) {
        super(10);
        this.services = services;
        getStyleClass().add("vue-marche");

        Label titre = new Label("Marché");
        titre.getStyleClass().add("titre-section");

        ToggleGroup groupe = new ToggleGroup();
        // FlowPane : fenêtre étroite (panneau d'alertes ouvert) → les filtres passent à la ligne au lieu d'être tronqués
        FlowPane boutonsFiltre = new FlowPane(0, 4);
        boutonsFiltre.getStyleClass().add("filtres");
        for (Filtre f : Filtre.values()) {
            ToggleButton bouton = new ToggleButton(f.libelle);
            bouton.setToggleGroup(groupe);
            bouton.setUserData(f);
            bouton.setSelected(f == Filtre.TOUTES);
            bouton.setMinWidth(Region.USE_PREF_SIZE);
            boutonsFiltre.getChildren().add(bouton);
        }
        groupe.selectedToggleProperty().addListener((obs, avant, apres) -> {
            if (apres == null) {
                avant.setSelected(true); // toujours un filtre actif
                return;
            }
            filtre = (Filtre) apres.getUserData();
            appliquerFiltre();
        });
        recherche.setPromptText("Rechercher un article…");
        recherche.textProperty().addListener((obs, avant, apres) -> appliquerFiltre());

        filtrees = new FilteredList<>(services.encheres().lignes());
        SortedList<LigneEnchere> triees = new SortedList<>(filtrees, ORDRE);
        liste.setItems(triees);
        liste.setCellFactory(l -> new CelluleEnchere());
        Label vide = new Label("Aucune enchère pour l'instant.\nCréez la première avec « + Nouvelle enchère ».");
        vide.getStyleClass().add("aide");
        liste.setPlaceholder(vide);
        VBox.setVgrow(liste, Priority.ALWAYS);

        getChildren().addAll(titre, boutonsFiltre, recherche, liste);
    }

    /** Ouvertes d'abord (celle qui finit le plus tôt en haut), puis terminées (plus récentes en haut). */
    private static final Comparator<LigneEnchere> ORDRE = Comparator
            .comparing((LigneEnchere l) -> !l.getResume().ouverte())
            .thenComparingLong(l -> l.getResume().ouverte() ? l.getResume().fin() : -l.getResume().fin());

    private void appliquerFiltre() {
        String moi = services.pseudo();
        String texte = recherche.getText().strip().toLowerCase(Locale.ROOT);
        filtrees.setPredicate(ligne -> {
            ResumeEnchere r = ligne.getResume();
            boolean garde = switch (filtre) {
                case TOUTES -> true;
                case OUVERTES -> r.ouverte();
                case MES_VENTES -> r.vendeur().equals(moi);
                case EN_TETE -> moi != null && moi.equals(r.meneur());
            };
            return garde && (texte.isEmpty() || r.titre().toLowerCase(Locale.ROOT).contains(texte));
        });
    }

    public ReadOnlyObjectProperty<LigneEnchere> selectionProperty() {
        return liste.getSelectionModel().selectedItemProperty();
    }

    /** Sélectionne une enchère (par exemple celle qu'on vient de créer). */
    public void selectionner(long idEnchere) {
        liste.getItems().stream().filter(l -> l.getId() == idEnchere).findFirst().ifPresent(l -> {
            liste.getSelectionModel().select(l);
            liste.scrollTo(l);
        });
    }

    /** Une « carte » d'enchère dans la liste, rafraîchie à chaque tic de l'horloge. */
    private final class CelluleEnchere extends ListCell<LigneEnchere> {
        private final Label titre = new Label();
        private final Label vendeur = new Label();
        private final Label offres = new Label();
        private final Label prix = new Label();
        private final Label temps = new Label();
        private final Label badge = new Label();
        private final HBox carte;
        private final InvalidationListener rafraichir = obs -> afficher();
        private LigneEnchere suivie;

        CelluleEnchere() {
            titre.getStyleClass().add("carte-titre");
            vendeur.getStyleClass().add("aide");
            offres.getStyleClass().add("aide");
            prix.getStyleClass().add("carte-prix");
            temps.getStyleClass().add("carte-temps");
            badge.getStyleClass().add("badge");
            // Liste étroite (fenêtre minimale, alertes ouvertes) : la carte prend la largeur de la
            // liste (largeur préférée nulle), les textes de gauche passent à la ligne, et le prix,
            // le temps et le badge, à droite, ne sont jamais coupés.
            setPrefWidth(0);
            for (Label l : new Label[] {titre, vendeur, offres}) {
                l.setWrapText(true);
                l.setMinHeight(Region.USE_PREF_SIZE);
            }
            for (Label l : new Label[] {prix, temps, badge}) {
                l.setMinWidth(Region.USE_PREF_SIZE);
            }
            badge.managedProperty().bind(badge.visibleProperty());
            VBox gauche = new VBox(2, titre, vendeur, offres);
            gauche.setMinWidth(0);
            HBox.setHgrow(gauche, Priority.ALWAYS);
            VBox droite = new VBox(4, prix, temps, badge);
            droite.setAlignment(Pos.CENTER_RIGHT);
            droite.setMinWidth(Region.USE_PREF_SIZE);
            carte = new HBox(10, gauche, droite);
            carte.setAlignment(Pos.CENTER_LEFT);
            carte.getStyleClass().add("carte-enchere");
            setContentDisplay(ContentDisplay.GRAPHIC_ONLY);
        }

        @Override
        protected void updateItem(LigneEnchere ligne, boolean vide) {
            super.updateItem(ligne, vide);
            if (suivie != null) { // la cellule est réutilisée : on cesse de suivre l'ancienne enchère
                suivie.resumeProperty().removeListener(rafraichir);
                services.horloge().maintenantProperty().removeListener(rafraichir);
                suivie = null;
            }
            if (vide || ligne == null) {
                setGraphic(null);
                return;
            }
            suivie = ligne;
            ligne.resumeProperty().addListener(rafraichir);
            services.horloge().maintenantProperty().addListener(rafraichir);
            afficher();
            setGraphic(carte);
        }

        private void afficher() {
            ResumeEnchere r = suivie.getResume();
            String moi = services.pseudo();
            long reste = r.fin() - services.horloge().maintenant();
            boolean vendue = !r.ouverte() && r.meneur() != null && r.reserveAtteinte();

            titre.setText(r.titre());
            vendeur.setText("par " + r.vendeur());
            offres.setText(r.nombreOffres() == 0 ? "aucune offre"
                    : r.nombreOffres() + " offre" + (r.nombreOffres() > 1 ? "s" : "") + " · en tête : " + r.meneur());
            prix.setText(Formats.montant(r.prixActuel() == null ? r.prixDepart() : r.prixActuel()));
            temps.setText(r.ouverte() ? Formats.tempsRestant(reste) : "terminée");
            temps.pseudoClassStateChanged(URGENT, r.ouverte() && reste < 10_000);
            carte.pseudoClassStateChanged(TERMINEE, !r.ouverte());

            String texteBadge;
            if (!r.ouverte()) {
                texteBadge = vendue ? "VENDUE" : "INVENDUE";
            } else if (r.vendeur().equals(moi)) {
                texteBadge = "VOTRE VENTE";
            } else if (moi != null && moi.equals(r.meneur())) {
                texteBadge = "EN TÊTE";
            } else {
                texteBadge = "";
            }
            badge.setText(texteBadge);
            badge.setVisible(!texteBadge.isEmpty());
        }
    }
}

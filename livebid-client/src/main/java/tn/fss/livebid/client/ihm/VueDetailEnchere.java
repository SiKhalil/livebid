package tn.fss.livebid.client.ihm;

import java.math.BigDecimal;
import java.util.Comparator;

import javafx.animation.FadeTransition;
import javafx.collections.transformation.SortedList;
import javafx.beans.InvalidationListener;
import javafx.beans.value.ChangeListener;
import javafx.collections.ListChangeListener;
import javafx.css.PseudoClass;
import javafx.geometry.Pos;
import javafx.scene.chart.LineChart;
import javafx.scene.chart.NumberAxis;
import javafx.scene.chart.XYChart;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.util.Duration;

import tn.fss.livebid.client.distant.ServeurIndisponibleException;
import tn.fss.livebid.client.etat.EtatConnexion;
import tn.fss.livebid.client.etat.LigneEnchere;
import tn.fss.livebid.client.service.ServicesClient;
import tn.fss.livebid.commun.dto.ResumeEnchere;
import tn.fss.livebid.commun.dto.VueOffre;
import tn.fss.livebid.commun.exception.OffreRefuseeException;

/**
 * Détail de l'enchère sélectionnée : prix, meneur, compte à rebours, saisie d'une offre,
 * historique et graphique.
 *
 * <p>L'offre part par RMI via {@link ServicesClient#placerOffre} (en arrière-plan) ; le bouton
 * est désactivé pendant l'envoi pour éviter un double clic. Le prix, le meneur et l'historique,
 * eux, se mettent à jour tout seuls grâce aux événements JMS.</p>
 */
public final class VueDetailEnchere extends StackPane {

    private static final PseudoClass URGENT = PseudoClass.getPseudoClass("urgent");
    private static final PseudoClass SUCCES = PseudoClass.getPseudoClass("succes");
    private static final PseudoClass ERREUR = PseudoClass.getPseudoClass("erreur");
    private static final PseudoClass AVERTISSEMENT = PseudoClass.getPseudoClass("avertissement");

    private final ServicesClient services;

    private final Label vide = new Label("Sélectionnez une enchère dans la liste,\nou créez-en une avec « + Nouvelle enchère ».");
    private final Label titre = new Label();
    private final Label sousTitre = new Label();
    private final Label description = new Label();
    private final Label prixLibelle = new Label();
    private final Label prix = new Label();
    private final Label meneur = new Label();
    private final Label temps = new Label();
    private final Label badgeProlongee = new Label();
    private final Label reserve = new Label();
    private final Label indication = new Label();
    private final Label retour = new Label();
    private final TextField montant = new TextField();
    private final Button plusPas = new Button("+ pas");
    private final Button encherir = new Button("Enchérir");
    private final TextField maximumAuto = new TextField();
    private final Button activerAuto = new Button("Activer");
    private final Label infoAuto = new Label();
    private final TableView<VueOffre> table = new TableView<>();
    private final XYChart.Series<Number, Number> serie = new XYChart.Series<>();
    private final VBox contenu;

    private final InvalidationListener rafraichir = obs -> afficherEtat();
    private final ListChangeListener<VueOffre> surHistorique = changement -> redessinerGraphique();
    private final ChangeListener<Boolean> surDetails = this::detailsChange;

    private LigneEnchere suivie;
    private boolean envoiEnCours;
    private int prolongationsVues;

    public VueDetailEnchere(ServicesClient services) {
        this.services = services;
        getStyleClass().add("vue-detail");
        // Serveur perdu ou retrouvé : le bouton « Enchérir » suit immédiatement
        services.etat().rmiProperty().addListener(obs -> {
            if (suivie != null) {
                afficherEtat();
            }
        });

        titre.getStyleClass().add("detail-titre");
        sousTitre.getStyleClass().add("aide");
        description.setWrapText(true);
        prixLibelle.getStyleClass().add("aide");
        prix.getStyleClass().add("detail-prix");
        temps.getStyleClass().add("detail-temps");
        badgeProlongee.getStyleClass().addAll("badge", "badge-prolongee");
        reserve.getStyleClass().add("aide");
        indication.getStyleClass().add("aide");
        retour.getStyleClass().add("retour");
        retour.setWrapText(true);
        vide.getStyleClass().add("aide");

        VBox blocPrix = bloc(prixLibelle, prix);
        VBox blocMeneur = bloc(libelle("Meilleur enchérisseur"), meneur);
        meneur.getStyleClass().add("detail-valeur");
        HBox ligneTemps = new HBox(8, temps, badgeProlongee);
        ligneTemps.setAlignment(Pos.CENTER_LEFT);
        VBox blocTemps = bloc(libelle("Temps restant"), ligneTemps);
        // FlowPane : si la place manque (panneau d'alertes ouvert), les blocs passent à la ligne
        // au lieu d'être tronqués
        FlowPane chiffres = new FlowPane(32, 8, blocPrix, blocMeneur, blocTemps);
        chiffres.getStyleClass().add("chiffres");
        for (Label l : new Label[] {prix, meneur, temps, prixLibelle}) {
            l.setMinWidth(Region.USE_PREF_SIZE);
        }

        montant.setPrefColumnCount(9);
        montant.setPromptText("Montant");
        montant.setOnAction(e -> encherir());
        encherir.getStyleClass().add("bouton-principal");
        encherir.setOnAction(e -> encherir());
        plusPas.setOnAction(e -> ajouterPas());
        HBox saisie = new HBox(8, montant, libelle("TND"), plusPas, encherir);
        saisie.setAlignment(Pos.CENTER_LEFT);

        // Enchère automatique : un maximum secret, le serveur enchérit à ma place
        maximumAuto.setPrefColumnCount(9);
        maximumAuto.setPromptText("Maximum");
        maximumAuto.setOnAction(e -> activerEnchereAuto());
        activerAuto.setOnAction(e -> activerEnchereAuto());
        infoAuto.getStyleClass().add("aide");
        infoAuto.setWrapText(true);
        // Dans une VBox, un texte « à la ligne » doit pouvoir prendre la hauteur dont il a besoin
        infoAuto.setMinHeight(Region.USE_PREF_SIZE);
        retour.setMinHeight(Region.USE_PREF_SIZE);
        indication.setWrapText(true);
        indication.setMinHeight(Region.USE_PREF_SIZE);
        Label titreAuto = new Label("Enchère automatique");
        titreAuto.getStyleClass().add("titre-auto");
        HBox saisieAuto = new HBox(8, maximumAuto, libelle("TND"), activerAuto);
        saisieAuto.setAlignment(Pos.CENTER_LEFT);
        VBox zoneAuto = new VBox(4, titreAuto, saisieAuto, infoAuto);
        zoneAuto.getStyleClass().add("zone-auto");

        VBox zoneOffre = new VBox(6, saisie, indication, retour, zoneAuto);
        zoneOffre.getStyleClass().add("zone-offre");

        TabPane onglets = new TabPane(new Tab("Historique des offres", construireTable()),
                new Tab("Graphique", construireGraphique()));
        onglets.setTabClosingPolicy(TabPane.TabClosingPolicy.UNAVAILABLE);
        VBox.setVgrow(onglets, Priority.ALWAYS);

        contenu = new VBox(12, titre, sousTitre, description, reserve, chiffres, zoneOffre, onglets);
        contenu.getStyleClass().add("detail-contenu");
        getChildren().addAll(vide, contenu);
        afficher(null);
    }

    /** Change l'enchère affichée ({@code null} = aucune). */
    public void afficher(LigneEnchere ligne) {
        if (ligne != null && ligne == suivie) {
            return; // même enchère (re-tri de la liste) : on garde la saisie et le dernier message
        }
        if (suivie != null) {
            suivie.resumeProperty().removeListener(rafraichir);
            suivie.descriptionProperty().removeListener(rafraichir);
            suivie.detailsChargesProperty().removeListener(surDetails);
            suivie.getHistorique().removeListener(surHistorique);
            suivie.monMaximumAutoProperty().removeListener(rafraichir);
            services.horloge().maintenantProperty().removeListener(rafraichir);
        }
        suivie = ligne;
        vide.setVisible(ligne == null);
        contenu.setVisible(ligne != null);
        if (ligne == null) {
            return;
        }
        ligne.resumeProperty().addListener(rafraichir);
        ligne.descriptionProperty().addListener(rafraichir);
        ligne.detailsChargesProperty().addListener(surDetails);
        ligne.getHistorique().addListener(surHistorique);
        ligne.monMaximumAutoProperty().addListener(rafraichir);
        services.horloge().maintenantProperty().addListener(rafraichir);

        // Vue triée, la plus récente en haut. Les montants étant strictement croissants, trier par
        // montant décroissant donne l'ordre exact, même pour deux offres dans la même seconde.
        // Le modèle lui-même n'est pas modifié.
        table.setItems(new SortedList<>(ligne.getHistorique(),
                Comparator.comparing(VueOffre::montant).reversed()));
        prolongationsVues = ligne.getResume().nombreProlongations();
        envoiEnCours = false;
        montant.setText(ligne.getResume().minimumProchaineOffre().toPlainString());
        maximumAuto.clear();
        afficherRetour("", null);
        afficherEtat();
        redessinerGraphique();
        if (!ligne.isDetailsCharges()) {
            services.consulter(ligne.getId());
        }
    }

    /** Historique devenu périmé (événement manqué) : on le recharge par RMI. */
    private void detailsChange(javafx.beans.value.ObservableValue<? extends Boolean> obs, Boolean avant, Boolean charges) {
        if (!charges && suivie != null) {
            services.consulter(suivie.getId());
        }
    }

    /** Recalcule tout l'affichage (appelé à chaque changement et à chaque tic de l'horloge). */
    private void afficherEtat() {
        ResumeEnchere r = suivie.getResume();
        String moi = services.pseudo();
        long reste = r.fin() - services.horloge().maintenant();
        boolean ouverte = r.ouverte();
        boolean vendue = !ouverte && r.meneur() != null && r.reserveAtteinte();

        titre.setText(r.titre());
        sousTitre.setText("Enchère n°" + r.id() + " · vendue par " + r.vendeur()
                + (suivie.getPas() != null ? " · pas de " + Formats.montant(suivie.getPas()) : ""));
        description.setText(suivie.getDescription());
        description.setVisible(!suivie.getDescription().isBlank());
        description.setManaged(description.isVisible());
        reserve.setText(!r.avecReserve() ? ""
                : r.reserveAtteinte() ? "✓ Prix de réserve atteint" : "Prix de réserve non atteint");
        reserve.setManaged(r.avecReserve());

        prixLibelle.setText(r.prixActuel() == null ? "Prix de départ" : "Prix actuel");
        prix.setText(Formats.montant(r.prixActuel() == null ? r.prixDepart() : r.prixActuel()));
        meneur.setText(r.meneur() == null ? "—" : r.meneur() + (r.meneur().equals(moi) ? " (vous)" : ""));
        temps.setText(ouverte ? Formats.tempsRestant(reste) : "Terminée");
        temps.pseudoClassStateChanged(URGENT, ouverte && reste < 10_000);

        badgeProlongee.setText("PROLONGÉE ×" + r.nombreProlongations());
        badgeProlongee.setVisible(ouverte && r.nombreProlongations() > 0);
        if (r.nombreProlongations() > prolongationsVues) {
            prolongationsVues = r.nombreProlongations();
            clignoter(badgeProlongee); // attire l'œil : l'enchère vient d'être prolongée
        }

        boolean serveurJoignable = services.etat().rmiProperty().get() == EtatConnexion.Statut.CONNECTE;
        boolean peutEncherir = ouverte && reste > 0 && serveurJoignable && !r.vendeur().equals(moi)
                && !(moi != null && moi.equals(r.meneur()));
        encherir.setDisable(!peutEncherir || envoiEnCours);
        plusPas.setDisable(!peutEncherir || envoiEnCours);
        montant.setDisable(!peutEncherir || envoiEnCours);

        if (ouverte && !serveurJoignable) {
            indication.setText("Serveur injoignable : les offres reprendront dès son retour.");
        } else if (!ouverte) {
            indication.setText(vendue ? "Enchère terminée — remportée par " + r.meneur() + " pour "
                    + Formats.montant(r.prixActuel()) + "." : "Enchère terminée — article invendu.");
        } else if (r.vendeur().equals(moi)) {
            indication.setText("C'est votre article : vous suivez les offres en direct.");
        } else if (moi != null && moi.equals(r.meneur())) {
            indication.setText("Vous êtes en tête. Vous serez prévenu si quelqu'un vous surenchérit.");
        } else {
            indication.setText("Offre minimum : " + Formats.montant(r.minimumProchaineOffre()));
        }

        // Pré-remplissage : si le champ n'est pas en cours d'édition et passe sous le minimum
        if (peutEncherir && !montant.isFocused()) {
            BigDecimal saisi = lireMontant(montant);
            if (saisi == null || saisi.compareTo(r.minimumProchaineOffre()) < 0) {
                montant.setText(r.minimumProchaineOffre().toPlainString());
            }
        }

        // Enchère automatique (possible même en tête, pour relever son maximum)
        boolean autoPossible = ouverte && reste > 0 && serveurJoignable && !r.vendeur().equals(moi);
        maximumAuto.setDisable(!autoPossible || envoiEnCours);
        activerAuto.setDisable(!autoPossible || envoiEnCours);
        BigDecimal monMax = suivie.getMonMaximumAuto();
        activerAuto.setText(monMax == null ? "Activer" : "Relever");
        if (r.vendeur().equals(moi)) {
            infoAuto.setText("Indisponible sur votre propre article.");
        } else if (monMax == null) {
            infoAuto.setText("Fixez un maximum secret : à chaque surenchère, le serveur enchérira pour vous "
                    + "du minimum nécessaire, sans jamais le dépasser.");
        } else if (!(moi != null && moi.equals(r.meneur())) && monMax.compareTo(r.minimumProchaineOffre()) < 0) {
            infoAuto.setText("Votre maximum automatique de " + Formats.montant(monMax)
                    + " a été dépassé : relevez-le pour reprendre la tête.");
        } else {
            infoAuto.setText("✓ Active jusqu'à " + Formats.montant(monMax) + " (connu de vous seul).");
        }
    }

    private void activerEnchereAuto() {
        if (suivie == null || activerAuto.isDisabled()) {
            return;
        }
        ResumeEnchere r = suivie.getResume();
        String moi = services.pseudo();
        BigDecimal minimum = moi.equals(r.meneur()) ? r.prixActuel().add(pasOuUn()) : r.minimumProchaineOffre();
        BigDecimal valeur = lireMontant(maximumAuto);
        if (valeur == null || valeur.signum() <= 0) {
            afficherRetour("Maximum invalide : saisissez un nombre, par exemple 250.", ERREUR);
            return;
        }
        if (valeur.compareTo(minimum) < 0) {
            afficherRetour("Le maximum doit être d'au moins " + Formats.montant(minimum) + ".", ERREUR);
            return;
        }
        long idEnchere = suivie.getId();
        envoiEnCours = true;
        afficherRetour("Activation de l'enchère automatique…", null);
        afficherEtat();
        services.definirEnchereAuto(idEnchere, valeur, recu -> {
            envoiEnCours = false;
            if (suivie != null && suivie.getId() == idEnchere) {
                maximumAuto.clear();
                boolean enTete = moi.equals(recu.meneur());
                afficherRetour("✓ Enchère automatique active jusqu'à " + Formats.montant(recu.maximum()) + ". "
                        + (enTete ? "Vous êtes en tête à " + Formats.montant(recu.prixActuel()) + "."
                                  : "Une autre enchère automatique plus haute garde la tête ("
                                    + Formats.montant(recu.prixActuel()) + ")."),
                        enTete ? SUCCES : AVERTISSEMENT);
                afficherEtat();
            }
        }, erreur -> {
            envoiEnCours = false;
            if (suivie != null && suivie.getId() == idEnchere) {
                afficherRetour("✗ " + ServicesClient.messageErreur(erreur), ERREUR);
                afficherEtat();
            }
        });
    }

    private BigDecimal pasOuUn() {
        return suivie.getPas() != null ? suivie.getPas() : BigDecimal.ONE;
    }

    private void encherir() {
        if (suivie == null || encherir.isDisabled()) {
            return;
        }
        ResumeEnchere r = suivie.getResume();
        BigDecimal valeur = lireMontant(montant);
        if (valeur == null || valeur.signum() <= 0) {
            afficherRetour("Montant invalide : saisissez un nombre, par exemple 125 ou 125,5.", ERREUR);
            return;
        }
        if (valeur.compareTo(r.minimumProchaineOffre()) < 0) {
            afficherRetour("Le minimum est de " + Formats.montant(r.minimumProchaineOffre()) + ".", ERREUR);
            return;
        }
        long idEnchere = suivie.getId();
        envoiEnCours = true;
        afficherRetour("Envoi de l'offre…", null);
        afficherEtat();
        services.placerOffre(idEnchere, valeur, recu -> {
            envoiEnCours = false;
            if (suivie != null && suivie.getId() == idEnchere) {
                String prolongation = recu.prolongee() ? " L'enchère est prolongée (anti-sniping)." : "";
                if (services.pseudo().equals(recu.meneur())) {
                    afficherRetour("✓ Offre de " + Formats.montant(recu.montant()) + " acceptée : vous êtes en tête."
                            + prolongation, SUCCES);
                } else {
                    // Acceptée, puis aussitôt dépassée par l'enchère automatique d'un autre utilisateur
                    afficherRetour("Offre de " + Formats.montant(recu.montant()) + " acceptée, mais aussitôt dépassée "
                            + "par une enchère automatique : le prix est maintenant de "
                            + Formats.montant(recu.prixActuel()) + "." + prolongation, AVERTISSEMENT);
                }
                afficherEtat();
            }
        }, erreur -> {
            envoiEnCours = false;
            if (suivie != null && suivie.getId() == idEnchere) {
                if (erreur instanceof OffreRefuseeException refus && refus.getMinimumProchaineOffre() != null) {
                    montant.setText(refus.getMinimumProchaineOffre().toPlainString());
                }
                if (erreur instanceof ServeurIndisponibleException) {
                    // Cas délicat : la connexion a coupé PENDANT l'appel. L'offre a pu arriver au
                    // serveur (et la réponse se perdre)… ou pas. On ne devine pas : l'état sera
                    // relu sur le serveur dès son retour. Renvoyer la même offre serait sans
                    // danger : le serveur la refuserait (« déjà en tête » ou « trop basse »).
                    afficherRetour("✗ Connexion perdue pendant l'envoi : l'offre n'a peut-être pas été reçue. "
                            + "L'enchère sera vérifiée auprès du serveur dès son retour.", ERREUR);
                } else {
                    afficherRetour("✗ " + ServicesClient.messageErreur(erreur), ERREUR);
                }
                afficherEtat();
            }
        });
    }

    private void ajouterPas() {
        ResumeEnchere r = suivie.getResume();
        BigDecimal pas = suivie.getPas() != null ? suivie.getPas() : BigDecimal.ONE;
        BigDecimal actuel = lireMontant(montant);
        BigDecimal base = actuel == null || actuel.compareTo(r.minimumProchaineOffre()) < 0
                ? r.minimumProchaineOffre().subtract(pas) : actuel;
        montant.setText(base.add(pas).toPlainString());
    }

    private static BigDecimal lireMontant(TextField champ) {
        try {
            return Formats.lireMontant(champ.getText());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private void afficherRetour(String texte, PseudoClass genre) {
        retour.setText(texte);
        retour.pseudoClassStateChanged(SUCCES, genre == SUCCES);
        retour.pseudoClassStateChanged(ERREUR, genre == ERREUR);
        retour.pseudoClassStateChanged(AVERTISSEMENT, genre == AVERTISSEMENT);
    }

    // ------------------------------------------------------------ historique et graphique

    private TableView<VueOffre> construireTable() {
        TableColumn<VueOffre, String> heure = new TableColumn<>("Heure");
        heure.setCellValueFactory(c -> new ReadOnlyStringWrapper(Formats.heure(c.getValue().horodatage())));
        TableColumn<VueOffre, String> qui = new TableColumn<>("Enchérisseur");
        qui.setCellValueFactory(c -> new ReadOnlyStringWrapper(
                c.getValue().encherisseur() + (c.getValue().automatique() ? "  (automatique)" : "")));
        TableColumn<VueOffre, String> combien = new TableColumn<>("Montant");
        combien.setCellValueFactory(c -> new ReadOnlyStringWrapper(Formats.montant(c.getValue().montant())));
        table.getColumns().addAll(java.util.List.of(heure, qui, combien));
        table.getColumns().forEach(colonne -> colonne.setSortable(false));
        table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_ALL_COLUMNS);
        table.setPlaceholder(new Label("Aucune offre pour l'instant."));
        return table;
    }

    private LineChart<Number, Number> construireGraphique() {
        NumberAxis axeX = new NumberAxis();
        axeX.setLabel("Offre n°");
        axeX.setTickUnit(1);
        axeX.setMinorTickVisible(false);
        NumberAxis axeY = new NumberAxis();
        axeY.setLabel("Montant (TND)");
        axeY.setForceZeroInRange(false);
        LineChart<Number, Number> graphique = new LineChart<>(axeX, axeY);
        graphique.setAnimated(false);
        graphique.setLegendVisible(false);
        graphique.getData().add(serie);
        return graphique;
    }

    private void redessinerGraphique() {
        serie.getData().clear();
        if (suivie == null) {
            return;
        }
        java.util.List<VueOffre> offres = suivie.getHistorique().stream()
                .sorted(Comparator.comparing(VueOffre::montant)).toList();
        for (int i = 0; i < offres.size(); i++) {
            serie.getData().add(new XYChart.Data<>(i + 1, offres.get(i).montant().doubleValue()));
        }
    }

    // ------------------------------------------------------------ outils

    private static Label libelle(String texte) {
        Label l = new Label(texte);
        l.getStyleClass().add("aide");
        return l;
    }

    private static VBox bloc(javafx.scene.Node haut, javafx.scene.Node bas) {
        VBox bloc = new VBox(2, haut, bas);
        bloc.setMinWidth(Region.USE_PREF_SIZE);
        return bloc;
    }

    private static void clignoter(Label badge) {
        FadeTransition clignotement = new FadeTransition(Duration.millis(250), badge);
        clignotement.setFromValue(1);
        clignotement.setToValue(0.2);
        clignotement.setCycleCount(6);
        clignotement.setAutoReverse(true);
        clignotement.play();
    }
}

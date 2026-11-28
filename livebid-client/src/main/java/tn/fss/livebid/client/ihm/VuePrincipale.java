package tn.fss.livebid.client.ihm;

import javafx.application.Platform;
import javafx.beans.binding.Bindings;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.SplitPane;
import javafx.scene.control.ToggleButton;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.stage.Window;

import tn.fss.livebid.client.ihm.composant.Voyant;
import tn.fss.livebid.client.ihm.composant.ZoneToasts;
import tn.fss.livebid.client.service.ServicesClient;
import tn.fss.livebid.commun.evenement.NotificationUtilisateur;

/**
 * Fenêtre principale : en-tête (utilisateur, voyants RMI/JMS, actions), marché à gauche,
 * détail à droite, alertes repliables, barre d'état, et toasts par-dessus le tout.
 */
public final class VuePrincipale extends StackPane {

    private final VueMarche marche;

    public VuePrincipale(ServicesClient services) {
        getStyleClass().add("vue-principale");
        marche = new VueMarche(services);
        VueDetailEnchere detail = new VueDetailEnchere(services);
        // Quand un prix change, la liste se re-trie et peut « désélectionner » l'enchère un instant.
        // On n'affiche donc le vide que si la sélection est TOUJOURS vide une fois le tri terminé.
        marche.selectionProperty().addListener((obs, avant, apres) -> {
            if (apres != null) {
                detail.afficher(apres);
            } else {
                Platform.runLater(() -> {
                    if (marche.selectionProperty().get() == null) {
                        detail.afficher(null);
                    }
                });
            }
        });

        SplitPane centre = new SplitPane(marche, detail);
        centre.setDividerPositions(0.42);

        PanneauNotifications alertes = new PanneauNotifications(services.notifications());
        ZoneToasts toasts = new ZoneToasts();

        // ---- en-tête
        Label logo = new Label("LiveBid");
        logo.getStyleClass().add("logo");
        Region espace = new Region();
        HBox.setHgrow(espace, Priority.ALWAYS);
        Label utilisateur = new Label("Connecté : " + services.pseudo());
        utilisateur.getStyleClass().add("utilisateur");
        Voyant voyantRmi = new Voyant("RMI", "commandes", services.etat().rmiProperty());
        Voyant voyantJms = new Voyant("JMS", "direct", services.etat().jmsProperty());
        Button nouvelle = new Button("+ Nouvelle enchère");
        nouvelle.getStyleClass().add("bouton-principal");
        ToggleButton boutonAlertes = new ToggleButton();
        boutonAlertes.textProperty().bind(Bindings.createStringBinding(() -> {
            int n = services.notifications().nonLuesProperty().get();
            return n == 0 ? "Alertes" : "Alertes (" + n + ")";
        }, services.notifications().nonLuesProperty()));
        boutonAlertes.getStyleClass().add("bouton-alertes");
        alertes.visibleProperty().bind(boutonAlertes.selectedProperty());
        alertes.managedProperty().bind(boutonAlertes.selectedProperty());
        boutonAlertes.selectedProperty().addListener((obs, avant, ouvert) -> {
            if (ouvert) {
                services.notifications().toutMarquerLu();
            }
        });
        HBox entete = new HBox(14, logo, espace, utilisateur, voyantRmi, voyantJms, nouvelle, boutonAlertes);
        entete.setAlignment(Pos.CENTER_LEFT);
        entete.getStyleClass().add("entete");

        // Les alertes s'ouvrent en tiroir PAR-DESSUS le détail : le marché et le détail gardent
        // leur largeur, même dans une fenêtre de taille minimale.
        alertes.setMaxWidth(Region.USE_PREF_SIZE);
        StackPane centreEtAlertes = new StackPane(centre, alertes);
        StackPane.setAlignment(alertes, Pos.CENTER_RIGHT);
        BorderPane cadre = new BorderPane(centreEtAlertes);
        cadre.setTop(entete);
        cadre.setBottom(new BarreEtat(services.etat(), services.horloge()));

        getChildren().addAll(cadre, toasts);
        StackPane.setAlignment(toasts, Pos.BOTTOM_RIGHT);

        // ---- notifications privées (JMS) → toast
        services.setSurNotification(n -> toasts.afficher(genre(n), titre(n), n.message()));

        // ---- création d'une enchère (formulaire, puis RMI en arrière-plan)
        nouvelle.setOnAction(e -> {
            Window fenetre = getScene().getWindow();
            new DialogueNouvelleEnchere(fenetre).showAndWait().ifPresent(demande ->
                    services.creerEnchere(demande,
                            details -> {
                                toasts.afficher(ZoneToasts.Genre.SUCCES, "Enchère créée",
                                        "« " + details.resume().titre() + " » est ouverte aux offres.");
                                marche.selectionner(details.resume().id());
                            },
                            erreur -> toasts.afficher(ZoneToasts.Genre.ERREUR, "Création refusée",
                                    ServicesClient.messageErreur(erreur))));
        });
    }

    /** Sélectionne une enchère dans le marché. */
    public void selectionner(long idEnchere) {
        marche.selectionner(idEnchere);
    }

    private static ZoneToasts.Genre genre(NotificationUtilisateur n) {
        return switch (n.type()) {
            case SURENCHERI -> ZoneToasts.Genre.AVERTISSEMENT;
            case ENCHERE_GAGNEE, ENCHERE_VENDUE -> ZoneToasts.Genre.SUCCES;
            case ENCHERE_INVENDUE -> ZoneToasts.Genre.INFO;
        };
    }

    private static String titre(NotificationUtilisateur n) {
        return switch (n.type()) {
            case SURENCHERI -> "Vous avez été surenchéri";
            case ENCHERE_GAGNEE -> "Enchère remportée !";
            case ENCHERE_VENDUE -> "Article vendu";
            case ENCHERE_INVENDUE -> "Article invendu";
        };
    }
}

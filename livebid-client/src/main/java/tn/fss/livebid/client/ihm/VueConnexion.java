package tn.fss.livebid.client.ihm;

import java.util.regex.Pattern;

import javafx.beans.binding.Bindings;
import javafx.beans.binding.BooleanBinding;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.concurrent.Worker;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

import tn.fss.livebid.client.service.ServicesClient;

/**
 * Écran de connexion : adresse du serveur + pseudo.
 *
 * <p>Le bouton reste désactivé tant que la saisie est invalide (validation immédiate, côté
 * client). La connexion se fait en arrière-plan : l'écran affiche chaque étape (RMI, JMS,
 * chargement) et reste réactif. Le serveur revalide de toute façon le pseudo.</p>
 */
public final class VueConnexion extends StackPane {

    private static final Pattern PSEUDO = Pattern.compile("[A-Za-z0-9_]{3,20}");

    public VueConnexion(ServicesClient services, Runnable surConnecte, String messageInitial) {
        this(services, surConnecte, messageInitial, "localhost");
    }

    /** @param hoteParDefaut adresse pré-remplie dans le champ « Serveur » */
    public VueConnexion(ServicesClient services, Runnable surConnecte, String messageInitial, String hoteParDefaut) {
        getStyleClass().add("vue-connexion");

        Label logo = new Label("LiveBid");
        logo.getStyleClass().add("logo-grand");
        Label sousTitre = new Label("Enchères en temps réel");
        sousTitre.getStyleClass().add("sous-titre");

        Label lHote = new Label("Serveur");
        TextField hote = new TextField(hoteParDefaut);
        hote.setPromptText("localhost ou adresse IP");
        Label lPseudo = new Label("Pseudo");
        TextField pseudo = new TextField();
        pseudo.setPromptText("ex. alice");
        Label aide = new Label("3 à 20 caractères : lettres, chiffres ou _");
        aide.getStyleClass().add("aide");

        Button connecter = new Button("Se connecter");
        connecter.setDefaultButton(true);
        connecter.getStyleClass().add("bouton-principal");
        connecter.setMaxWidth(Double.MAX_VALUE);

        ProgressIndicator rond = new ProgressIndicator();
        rond.setPrefSize(18, 18);
        Label progression = new Label();
        progression.getStyleClass().add("aide");
        HBox ligneProgression = new HBox(8, rond, progression);
        ligneProgression.setAlignment(Pos.CENTER_LEFT);

        Label erreur = new Label(messageInitial == null ? "" : messageInitial);
        erreur.getStyleClass().add("message-erreur");
        erreur.setWrapText(true);
        erreur.managedProperty().bind(erreur.textProperty().isNotEmpty());
        erreur.visibleProperty().bind(erreur.textProperty().isNotEmpty());

        BooleanProperty enCours = new SimpleBooleanProperty(false);
        ligneProgression.visibleProperty().bind(enCours);
        ligneProgression.managedProperty().bind(enCours);
        BooleanBinding saisieInvalide = Bindings.createBooleanBinding(
                () -> hote.getText().isBlank() || !PSEUDO.matcher(pseudo.getText().strip()).matches(),
                hote.textProperty(), pseudo.textProperty());
        connecter.disableProperty().bind(saisieInvalide.or(enCours));
        hote.disableProperty().bind(enCours);
        pseudo.disableProperty().bind(enCours);
        pseudo.textProperty().addListener((obs, avant, apres) ->
                aide.pseudoClassStateChanged(javafx.css.PseudoClass.getPseudoClass("invalide"),
                        !apres.isEmpty() && !PSEUDO.matcher(apres.strip()).matches()));

        connecter.setOnAction(e -> {
            enCours.set(true);
            erreur.setText("");
            Worker<?> tache = services.connecter(hote.getText().strip(), pseudo.getText().strip(),
                    surConnecte,
                    message -> {
                        progression.textProperty().unbind();
                        enCours.set(false);
                        erreur.setText(message);
                    });
            progression.textProperty().bind(tache.messageProperty());
        });

        VBox carte = new VBox(10, logo, sousTitre, lHote, hote, lPseudo, pseudo, aide, connecter,
                ligneProgression, erreur);
        carte.getStyleClass().add("carte-connexion");
        carte.setMaxSize(380, USE_PREF_SIZE);
        getChildren().add(carte);
        javafx.application.Platform.runLater(pseudo::requestFocus);
    }
}

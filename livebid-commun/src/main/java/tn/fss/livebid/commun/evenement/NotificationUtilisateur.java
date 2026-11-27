package tn.fss.livebid.commun.evenement;

import java.math.BigDecimal;

/**
 * Notification privée envoyée dans la Queue {@code livebid.utilisateur.<destinataire>}.
 *
 * @param type             nature de la notification
 * @param destinataire     pseudo du destinataire
 * @param idEnchere        enchère concernée
 * @param titre            titre de l'enchère
 * @param montant          prix concerné (nouveau prix, prix final…), ou {@code null}
 * @param autreUtilisateur l'autre personne concernée (nouveau meneur, acheteur), ou {@code null}
 * @param heureServeur     heure du serveur à l'émission (ms)
 * @param instanceServeur  démarrage du serveur qui a émis la notification (voir
 *                         {@code InfosSession#instanceServeur})
 */
public record NotificationUtilisateur(
        TypeNotification type,
        String destinataire,
        long idEnchere,
        String titre,
        BigDecimal montant,
        String autreUtilisateur,
        long heureServeur,
        String instanceServeur) {

    /** Texte lisible, à afficher tel quel à l'utilisateur. */
    public String message() {
        String prix = montant == null ? "?" : montant.toPlainString();
        return switch (type) {
            case SURENCHERI -> "Vous avez été surenchéri sur « " + titre + " » : nouveau prix "
                    + prix + " TND par " + autreUtilisateur + ".";
            case ENCHERE_GAGNEE -> "Vous avez remporté « " + titre + " » pour " + prix + " TND !";
            case ENCHERE_VENDUE -> "Votre article « " + titre + " » est vendu à " + autreUtilisateur
                    + " pour " + prix + " TND.";
            case ENCHERE_INVENDUE -> "Votre article « " + titre
                    + " » n'a pas été vendu (aucune offre ou prix de réserve non atteint).";
        };
    }
}

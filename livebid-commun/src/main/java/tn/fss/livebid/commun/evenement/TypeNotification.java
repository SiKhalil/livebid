package tn.fss.livebid.commun.evenement;

/** Notifications PRIVÉES, envoyées dans la Queue d'un seul utilisateur. */
public enum TypeNotification {
    /** Pour l'ancien meneur : quelqu'un a fait une meilleure offre. */
    SURENCHERI,
    /** Pour le gagnant : l'enchère est remportée. */
    ENCHERE_GAGNEE,
    /** Pour le vendeur : l'article est vendu. */
    ENCHERE_VENDUE,
    /** Pour le vendeur : aucune offre, ou prix de réserve non atteint. */
    ENCHERE_INVENDUE
}

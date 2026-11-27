package tn.fss.livebid.serveur.domaine;

/**
 * Résultat d'une offre <b>acceptée</b> (les refus sont des exceptions).
 *
 * @param apres        état de l'enchère juste après l'offre
 * @param encherisseur auteur de l'offre
 * @param ancienMeneur ancien meilleur enchérisseur, à prévenir qu'il est surenchéri
 *                     ({@code null} pour la première offre)
 * @param prolongee    {@code true} si l'offre a déclenché une prolongation anti-sniping
 */
public record ResultatOffre(EtatEnchere apres, String encherisseur, String ancienMeneur, boolean prolongee) {
}

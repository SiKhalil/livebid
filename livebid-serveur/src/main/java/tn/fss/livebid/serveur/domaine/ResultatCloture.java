package tn.fss.livebid.serveur.domaine;

import java.math.BigDecimal;

/**
 * Résultat de la clôture d'une enchère.
 *
 * @param apres     état final de l'enchère (statut CLOTUREE)
 * @param vendue    {@code true} s'il y a au moins une offre et que la réserve est atteinte
 * @param gagnant   pseudo du gagnant, ou {@code null} si invendue
 * @param prixFinal prix final, ou {@code null} s'il n'y a eu aucune offre
 */
public record ResultatCloture(EtatEnchere apres, boolean vendue, String gagnant, BigDecimal prixFinal) {
}

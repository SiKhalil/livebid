package tn.fss.livebid.serveur.domaine;

import java.math.BigDecimal;

/**
 * Une offre acceptée (immuable).
 *
 * @param encherisseur pseudo de l'enchérisseur
 * @param montant      montant en TND
 * @param horodatage   heure du serveur (ms) à laquelle l'offre a été acceptée
 */
public record Offre(String encherisseur, BigDecimal montant, long horodatage) {
}

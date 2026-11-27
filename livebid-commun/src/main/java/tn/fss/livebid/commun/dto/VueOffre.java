package tn.fss.livebid.commun.dto;

import java.io.Serial;
import java.io.Serializable;
import java.math.BigDecimal;

/**
 * Une offre de l'historique, telle qu'affichée au client.
 *
 * @param horodatage heure du serveur (ms) à laquelle l'offre a été acceptée
 */
public record VueOffre(String encherisseur, BigDecimal montant, long horodatage) implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;
}

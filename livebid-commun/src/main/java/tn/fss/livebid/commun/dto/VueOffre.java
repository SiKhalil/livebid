package tn.fss.livebid.commun.dto;

import java.io.Serial;
import java.io.Serializable;
import java.math.BigDecimal;

/**
 * Une offre de l'historique, telle qu'affichée au client.
 *
 * @param horodatage  heure du serveur (ms) à laquelle l'offre a été acceptée
 * @param automatique {@code true} si l'offre a été placée par le serveur pour le compte de
 *                    l'enchérisseur (enchère automatique)
 */
public record VueOffre(String encherisseur, BigDecimal montant, long horodatage, boolean automatique)
        implements Serializable {

    @Serial
    private static final long serialVersionUID = 2L;
}

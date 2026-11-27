package tn.fss.livebid.commun.dto;

import java.io.Serial;
import java.io.Serializable;
import java.math.BigDecimal;

/**
 * Reçu de l'activation (ou du relèvement) d'une enchère automatique.
 *
 * @param maximum      le maximum secret enregistré
 * @param meneur       meilleur enchérisseur après l'opération (le serveur a peut-être déjà
 *                     enchéri pour vous)
 * @param prixActuel   prix après l'opération, ou {@code null} s'il n'y a toujours aucune offre
 * @param version      version de l'enchère après l'opération
 * @param heureServeur heure du serveur (ms)
 */
public record RecuEnchereAuto(
        long idEnchere,
        BigDecimal maximum,
        String meneur,
        BigDecimal prixActuel,
        long version,
        long heureServeur) implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;
}

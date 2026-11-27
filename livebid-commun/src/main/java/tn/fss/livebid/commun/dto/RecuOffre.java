package tn.fss.livebid.commun.dto;

import java.io.Serial;
import java.io.Serializable;
import java.math.BigDecimal;

/**
 * Reçu d'une offre <b>acceptée</b> (un refus arrive sous forme d'exception).
 *
 * <p>Une offre acceptée peut être <b>aussitôt dépassée</b> par une enchère automatique d'un
 * autre utilisateur, dans la même opération atomique : {@link #meneur()} et
 * {@link #prixActuel()} donnent donc l'état FINAL de l'enchère, après ces réponses.</p>
 *
 * @param montant      montant de l'offre proposée
 * @param fin          échéance de l'enchère après l'opération (peut avoir été prolongée)
 * @param prolongee    {@code true} si l'opération a déclenché l'anti-sniping
 * @param version      version de l'enchère après l'opération
 * @param heureServeur heure du serveur au moment de l'acceptation (ms)
 * @param meneur       meilleur enchérisseur après l'opération
 * @param prixActuel   prix après l'opération
 */
public record RecuOffre(
        long idEnchere,
        BigDecimal montant,
        long fin,
        boolean prolongee,
        long version,
        long heureServeur,
        String meneur,
        BigDecimal prixActuel) implements Serializable {

    @Serial
    private static final long serialVersionUID = 2L;
}

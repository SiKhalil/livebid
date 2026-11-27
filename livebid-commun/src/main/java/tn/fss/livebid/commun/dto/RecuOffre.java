package tn.fss.livebid.commun.dto;

import java.io.Serial;
import java.io.Serializable;
import java.math.BigDecimal;

/**
 * Reçu d'une offre <b>acceptée</b> (un refus arrive sous forme d'exception).
 *
 * <p>Le client met son écran à jour tout de suite avec ce reçu ; l'événement JMS
 * correspondant (même version), qui arrivera ensuite, sera simplement ignoré.</p>
 *
 * @param fin          échéance de l'enchère après l'offre (peut avoir été prolongée)
 * @param prolongee    {@code true} si l'offre a déclenché l'anti-sniping
 * @param version      version de l'enchère après l'offre
 * @param heureServeur heure du serveur au moment de l'acceptation (ms)
 */
public record RecuOffre(
        long idEnchere,
        BigDecimal montant,
        long fin,
        boolean prolongee,
        long version,
        long heureServeur) implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;
}

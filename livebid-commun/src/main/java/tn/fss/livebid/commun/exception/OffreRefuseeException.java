package tn.fss.livebid.commun.exception;

import java.io.Serial;
import java.math.BigDecimal;
import java.util.Objects;

/**
 * Offre refusée par le serveur. Le refus est décidé <b>avant</b> toute modification
 * de l'enchère : un refus ne change donc jamais l'état et ne publie aucun événement.
 */
public class OffreRefuseeException extends ExceptionLiveBid {

    @Serial
    private static final long serialVersionUID = 1L;

    private final RaisonRefus raison;
    private final BigDecimal minimumProchaineOffre;

    /**
     * @param raison                raison du refus
     * @param minimumProchaineOffre montant minimum accepté au moment du refus (peut être {@code null})
     * @param message               message lisible, affiché à l'utilisateur
     */
    public OffreRefuseeException(RaisonRefus raison, BigDecimal minimumProchaineOffre, String message) {
        super(message);
        this.raison = Objects.requireNonNull(raison, "raison");
        this.minimumProchaineOffre = minimumProchaineOffre;
    }

    public RaisonRefus getRaison() {
        return raison;
    }

    /** Montant minimum accepté au moment du refus, ou {@code null} si sans objet. */
    public BigDecimal getMinimumProchaineOffre() {
        return minimumProchaineOffre;
    }
}

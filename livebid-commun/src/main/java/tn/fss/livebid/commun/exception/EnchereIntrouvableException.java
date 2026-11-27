package tn.fss.livebid.commun.exception;

import java.io.Serial;

/** Aucune enchère ne porte l'identifiant demandé. */
public class EnchereIntrouvableException extends ExceptionLiveBid {

    @Serial
    private static final long serialVersionUID = 1L;

    private final long idEnchere;

    public EnchereIntrouvableException(long idEnchere) {
        super("Enchère introuvable : n°" + idEnchere + ".");
        this.idEnchere = idEnchere;
    }

    public long getIdEnchere() {
        return idEnchere;
    }
}

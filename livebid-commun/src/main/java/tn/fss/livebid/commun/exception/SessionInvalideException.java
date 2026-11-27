package tn.fss.livebid.commun.exception;

import java.io.Serial;

/**
 * Le jeton de session est inconnu ou a expiré (aucun signe de vie depuis trop longtemps).
 * Le client doit se reconnecter.
 */
public class SessionInvalideException extends ExceptionLiveBid {

    @Serial
    private static final long serialVersionUID = 1L;

    public SessionInvalideException() {
        super("Session inconnue ou expirée : veuillez vous reconnecter.");
    }
}

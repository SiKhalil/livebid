package tn.fss.livebid.commun.exception;

import java.io.Serial;

/**
 * Donnée saisie invalide (formulaire de création, pseudo…).
 *
 * <p>Le serveur revalide toujours ce que le client a déjà contrôlé : on ne fait jamais
 * confiance au client. Le nom du champ permet à l'IHM d'afficher l'erreur au bon endroit.</p>
 */
public class ValidationException extends ExceptionLiveBid {

    @Serial
    private static final long serialVersionUID = 1L;

    private final String champ;

    public ValidationException(String champ, String message) {
        super(message);
        this.champ = champ;
    }

    /** Nom du champ concerné (ex. {@code "titre"}), utilisé par l'IHM. */
    public String getChamp() {
        return champ;
    }
}

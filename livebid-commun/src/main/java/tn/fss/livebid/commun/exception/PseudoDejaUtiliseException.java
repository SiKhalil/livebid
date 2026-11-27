package tn.fss.livebid.commun.exception;

import java.io.Serial;

/**
 * Le pseudo est déjà utilisé par une session active.
 *
 * <p>Pourquoi l'interdire ? Chaque utilisateur aura sa propre file JMS privée
 * ({@code livebid.utilisateur.<pseudo>}). Deux clients avec le même pseudo se partageraient
 * cette file, et chaque notification n'arriverait qu'à l'un des deux (une Queue délivre
 * chaque message à UN seul consommateur).</p>
 */
public class PseudoDejaUtiliseException extends ExceptionLiveBid {

    @Serial
    private static final long serialVersionUID = 1L;

    public PseudoDejaUtiliseException(String pseudo) {
        super("Le pseudo « " + pseudo + " » est déjà connecté.");
    }
}

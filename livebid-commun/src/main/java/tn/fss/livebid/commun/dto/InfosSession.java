package tn.fss.livebid.commun.dto;

import java.io.Serial;
import java.io.Serializable;

/**
 * Réponse à une connexion réussie.
 *
 * @param jeton           identifiant secret de la session, à joindre à chaque appel suivant
 * @param pseudo          pseudo accepté
 * @param heureServeur    heure du serveur (ms) : le client en déduit le décalage entre son
 *                        horloge et celle du serveur, pour afficher des comptes à rebours justes
 * @param instanceServeur identifiant de CE démarrage du serveur. Les notifications persistantes
 *                        d'un démarrage précédent (enchères qui n'existent plus) sont ignorées
 */
public record InfosSession(String jeton, String pseudo, long heureServeur, String instanceServeur)
        implements Serializable {

    @Serial
    private static final long serialVersionUID = 2L;
}

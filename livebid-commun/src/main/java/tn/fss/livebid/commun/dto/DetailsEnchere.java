package tn.fss.livebid.commun.dto;

import java.io.Serial;
import java.io.Serializable;
import java.math.BigDecimal;
import java.util.List;

/**
 * Vue complète d'une enchère, pour l'écran de détail.
 *
 * @param resume         les informations de la liste du marché
 * @param description    description de l'article
 * @param pas            écart minimum entre deux offres
 * @param offres         historique des offres acceptées, de la plus ancienne à la plus récente
 * @param heureServeur   heure du serveur au moment de la réponse (ms)
 * @param monMaximumAuto maximum de l'enchère automatique de L'APPELANT, ou {@code null}.
 *                       Les maximums des autres utilisateurs ne sont jamais envoyés (secrets).
 */
public record DetailsEnchere(
        ResumeEnchere resume,
        String description,
        BigDecimal pas,
        List<VueOffre> offres,
        long heureServeur,
        BigDecimal monMaximumAuto) implements Serializable {

    @Serial
    private static final long serialVersionUID = 2L;
}

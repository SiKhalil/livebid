package tn.fss.livebid.commun.dto;

import java.io.Serial;
import java.io.Serializable;
import java.math.BigDecimal;

/**
 * Données saisies par le vendeur pour créer une enchère.
 *
 * <p>Un {@code record} est immuable : une fois construit, il ne peut plus changer, ce qui
 * le rend sûr à partager entre threads. Il est {@link Serializable} car RMI transmet les
 * objets non distants <b>par copie</b> (sérialisation).</p>
 *
 * @param titre         titre de l'article (obligatoire, 60 caractères max.)
 * @param description   description (500 caractères max., peut être vide)
 * @param prixDepart    prix de départ en TND (> 0)
 * @param pas           écart minimum entre deux offres, en TND (> 0)
 * @param prixReserve   prix de réserve secret, ou {@code null} s'il n'y en a pas
 * @param dureeSecondes durée de l'enchère en secondes
 */
public record DemandeNouvelleEnchere(
        String titre,
        String description,
        BigDecimal prixDepart,
        BigDecimal pas,
        BigDecimal prixReserve,
        long dureeSecondes) implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;
}

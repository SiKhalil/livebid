package tn.fss.livebid.commun.dto;

import java.io.Serial;
import java.io.Serializable;
import java.math.BigDecimal;

/**
 * Ce que le client sait d'une enchère pour l'afficher dans la liste du marché.
 *
 * <p>Le prix de réserve lui-même n'est jamais envoyé (il est secret) : seulement le fait
 * qu'il existe et s'il est atteint.</p>
 *
 * @param prixActuel            dernière offre acceptée, ou {@code null} s'il n'y en a aucune
 * @param minimumProchaineOffre montant minimum de la prochaine offre
 * @param meneur                meilleur enchérisseur actuel, ou {@code null}
 * @param fin                   échéance, en heure du serveur (ms)
 * @param version               incrémentée à chaque changement ; sert à ignorer les
 *                              informations plus anciennes que celles déjà affichées
 */
public record ResumeEnchere(
        long id,
        String titre,
        String vendeur,
        BigDecimal prixDepart,
        BigDecimal prixActuel,
        BigDecimal minimumProchaineOffre,
        String meneur,
        int nombreOffres,
        long fin,
        boolean ouverte,
        boolean avecReserve,
        boolean reserveAtteinte,
        int nombreProlongations,
        long version) implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;
}

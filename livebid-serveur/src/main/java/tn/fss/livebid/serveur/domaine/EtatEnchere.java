package tn.fss.livebid.serveur.domaine;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

/**
 * Photo <b>cohérente</b> et immuable de l'état d'une enchère à un instant donné.
 *
 * <p>Elle est prise sous le verrou de l'enchère : tous ses champs correspondent au même
 * moment (jamais le prix de l'offre N avec le meneur de l'offre N-1). Comme elle est
 * immuable, on peut ensuite la transmettre à d'autres threads (publication JMS,
 * réponse RMI) sans aucune synchronisation.</p>
 *
 * <p>Le prix de réserve est présent ici (côté serveur) ; il est masqué dans les DTO
 * envoyés aux clients, qui ne voient que « réserve atteinte : oui / non ».</p>
 *
 * @param prixActuel dernière offre acceptée, ou {@code null} s'il n'y en a aucune
 * @param meneur     meilleur enchérisseur, ou {@code null}
 * @param version    numéro incrémenté à chaque changement ; les clients ignorent les
 *                   événements dont la version n'est pas plus récente que la leur
 * @param maximaAuto maximums SECRETS des enchères automatiques (pseudo → maximum) ; jamais
 *                   diffusés : chaque utilisateur ne reçoit que le sien
 */
public record EtatEnchere(
        long id,
        String titre,
        String description,
        String vendeur,
        BigDecimal prixDepart,
        BigDecimal pas,
        BigDecimal prixReserve,
        BigDecimal prixActuel,
        String meneur,
        List<Offre> offres,
        long creeLe,
        long fin,
        StatutEnchere statut,
        int nombreProlongations,
        long version,
        Map<String, BigDecimal> maximaAuto) {

    /** {@code true} si aucun prix de réserve n'a été fixé, ou s'il est atteint. */
    public boolean reserveAtteinte() {
        return prixReserve == null
                || (prixActuel != null && prixActuel.compareTo(prixReserve) >= 0);
    }

    /** Montant minimum de la prochaine offre : prix de départ, ou prix actuel + pas. */
    public BigDecimal minimumProchaineOffre() {
        return prixActuel == null ? prixDepart : prixActuel.add(pas);
    }

    public int nombreOffres() {
        return offres.size();
    }
}

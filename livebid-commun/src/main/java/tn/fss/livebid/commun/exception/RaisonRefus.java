package tn.fss.livebid.commun.exception;

/**
 * Raisons possibles du refus d'une offre. Le client s'en sert pour adapter l'affichage
 * (par exemple pré-remplir le montant minimum après {@link #MONTANT_TROP_BAS}).
 */
public enum RaisonRefus {
    /** L'enchère est terminée (ou l'échéance est dépassée selon l'horloge du serveur). */
    ENCHERE_TERMINEE,
    /** Le vendeur ne peut pas enchérir sur son propre article. */
    PROPRE_ENCHERE,
    /** L'utilisateur est déjà le meilleur enchérisseur. */
    DEJA_MENEUR,
    /** Le montant est inférieur au minimum (prix de départ, ou prix actuel + pas). */
    MONTANT_TROP_BAS,
    /** Le montant est absent, négatif ou a plus de 3 décimales (millimes). */
    MONTANT_INVALIDE
}

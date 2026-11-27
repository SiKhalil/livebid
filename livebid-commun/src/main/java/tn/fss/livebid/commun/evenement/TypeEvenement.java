package tn.fss.livebid.commun.evenement;

/** Événements PUBLICS diffusés à tous les clients sur le Topic. */
public enum TypeEvenement {
    /** Une nouvelle enchère vient d'ouvrir. */
    ENCHERE_CREEE,
    /** Une offre vient d'être acceptée (avec éventuellement une prolongation anti-sniping). */
    OFFRE_PLACEE,
    /** Une enchère vient de se terminer. */
    ENCHERE_CLOTUREE
}

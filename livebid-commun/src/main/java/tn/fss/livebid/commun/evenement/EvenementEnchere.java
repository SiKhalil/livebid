package tn.fss.livebid.commun.evenement;

import tn.fss.livebid.commun.dto.ResumeEnchere;
import tn.fss.livebid.commun.dto.VueOffre;

/**
 * Événement public publié sur le Topic {@code livebid.encheres.evenements}.
 *
 * <p>Il transporte l'<b>état complet</b> de l'enchère (avec sa {@code version}) et pas seulement
 * ce qui a changé : un client qui a manqué un événement est remis à jour par le suivant, et il
 * peut ignorer tout événement dont la version n'est pas plus récente que la sienne.</p>
 *
 * @param type          nature de l'événement
 * @param enchere       état de l'enchère juste après le changement
 * @param derniereOffre l'offre acceptée (pour {@link TypeEvenement#OFFRE_PLACEE}), sinon {@code null}
 * @param prolongee     {@code true} si l'offre a prolongé l'enchère (anti-sniping)
 * @param gagnant       gagnant (pour {@link TypeEvenement#ENCHERE_CLOTUREE} si vendue), sinon {@code null}
 * @param vendue        pour une clôture : {@code true} si l'article est vendu
 * @param heureServeur  heure du serveur à l'émission (ms)
 */
public record EvenementEnchere(
        TypeEvenement type,
        ResumeEnchere enchere,
        VueOffre derniereOffre,
        boolean prolongee,
        String gagnant,
        boolean vendue,
        long heureServeur) {
}

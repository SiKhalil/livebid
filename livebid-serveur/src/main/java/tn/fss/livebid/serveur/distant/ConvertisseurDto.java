package tn.fss.livebid.serveur.distant;

import java.util.List;

import tn.fss.livebid.commun.dto.DetailsEnchere;
import tn.fss.livebid.commun.dto.ResumeEnchere;
import tn.fss.livebid.commun.dto.VueOffre;
import tn.fss.livebid.serveur.domaine.EtatEnchere;
import tn.fss.livebid.serveur.domaine.Offre;
import tn.fss.livebid.serveur.domaine.StatutEnchere;

/**
 * Conversion des objets du domaine (internes au serveur) en DTO (envoyés aux clients).
 *
 * <p>Pourquoi ne pas envoyer directement {@link EtatEnchere} ? Pour ne pas exposer l'interne
 * du serveur : le DTO fait partie du contrat partagé et ne contient que ce que le client a le
 * droit de voir. Le prix de réserve et les maximums des enchères automatiques restent secrets.</p>
 *
 * <p>Utilisée par les deux « sorties » du serveur : les réponses RMI et les messages JMS.</p>
 */
public final class ConvertisseurDto {

    private ConvertisseurDto() {
    }

    public static ResumeEnchere resume(EtatEnchere e) {
        return new ResumeEnchere(e.id(), e.titre(), e.vendeur(), e.prixDepart(), e.prixActuel(),
                e.minimumProchaineOffre(), e.meneur(), e.nombreOffres(), e.fin(),
                e.statut() == StatutEnchere.OUVERTE, e.prixReserve() != null, e.reserveAtteinte(),
                e.nombreProlongations(), e.version());
    }

    public static VueOffre offre(Offre o) {
        return new VueOffre(o.encherisseur(), o.montant(), o.horodatage(), o.automatique());
    }

    /**
     * @param demandeur pseudo de l'utilisateur qui demande le détail : seul SON maximum
     *                  d'enchère automatique est inclus ({@code null} = aucun)
     */
    public static DetailsEnchere details(EtatEnchere e, long heureServeur, String demandeur) {
        List<VueOffre> offres = e.offres().stream().map(ConvertisseurDto::offre).toList();
        return new DetailsEnchere(resume(e), e.description(), e.pas(), offres, heureServeur,
                demandeur == null ? null : e.maximaAuto().get(demandeur));
    }
}

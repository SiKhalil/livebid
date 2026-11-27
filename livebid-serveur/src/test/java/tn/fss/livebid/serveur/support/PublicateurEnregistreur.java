package tn.fss.livebid.serveur.support;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import tn.fss.livebid.serveur.domaine.EtatEnchere;
import tn.fss.livebid.serveur.domaine.ResultatCloture;
import tn.fss.livebid.serveur.domaine.ResultatOffre;
import tn.fss.livebid.serveur.messagerie.PublicateurEvenements;

/**
 * Faux publicateur qui enregistre les événements dans l'ordre où ils sont émis (à la place
 * de JMS). Thread-safe : plusieurs threads peuvent l'appeler en même temps.
 */
public final class PublicateurEnregistreur implements PublicateurEvenements {

    /** Un événement enregistré : son type, l'enchère concernée et la version de l'état. */
    public record Evenement(String type, long idEnchere, long version) {
    }

    private final List<Evenement> evenements = new CopyOnWriteArrayList<>();
    private final List<ResultatOffre> offres = new CopyOnWriteArrayList<>();
    private final List<ResultatCloture> clotures = new CopyOnWriteArrayList<>();

    @Override
    public void enchereCreee(EtatEnchere enchere) {
        evenements.add(new Evenement("CREEE", enchere.id(), enchere.version()));
    }

    @Override
    public void offrePlacee(ResultatOffre resultat) {
        offres.add(resultat);
        evenements.add(new Evenement("OFFRE", resultat.apres().id(), resultat.apres().version()));
    }

    @Override
    public void enchereCloturee(ResultatCloture resultat) {
        clotures.add(resultat);
        evenements.add(new Evenement("CLOTUREE", resultat.apres().id(), resultat.apres().version()));
    }

    public List<Evenement> evenements() {
        return List.copyOf(evenements);
    }

    public List<ResultatOffre> offres() {
        return List.copyOf(offres);
    }

    public List<ResultatCloture> clotures() {
        return List.copyOf(clotures);
    }
}

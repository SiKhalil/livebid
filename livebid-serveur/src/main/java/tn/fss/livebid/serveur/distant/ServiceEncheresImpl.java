package tn.fss.livebid.serveur.distant;

import java.math.BigDecimal;
import java.rmi.server.RemoteServer;
import java.rmi.server.ServerNotActiveException;
import java.time.Clock;
import java.util.List;
import java.util.Objects;
import java.util.logging.Logger;

import tn.fss.livebid.commun.distant.ServiceEncheres;
import tn.fss.livebid.commun.dto.DemandeNouvelleEnchere;
import tn.fss.livebid.commun.dto.DetailsEnchere;
import tn.fss.livebid.commun.dto.InfosSession;
import tn.fss.livebid.commun.dto.RecuEnchereAuto;
import tn.fss.livebid.commun.dto.RecuOffre;
import tn.fss.livebid.commun.dto.ResumeEnchere;
import tn.fss.livebid.commun.exception.EnchereIntrouvableException;
import tn.fss.livebid.commun.exception.OffreRefuseeException;
import tn.fss.livebid.commun.exception.PseudoDejaUtiliseException;
import tn.fss.livebid.commun.exception.SessionInvalideException;
import tn.fss.livebid.commun.exception.ValidationException;
import tn.fss.livebid.serveur.domaine.EtatEnchere;
import tn.fss.livebid.serveur.domaine.ResultatOffre;
import tn.fss.livebid.serveur.service.GestionnaireEncheres;
import tn.fss.livebid.serveur.service.GestionnaireSessions;

/**
 * <b>Implémentation de l'objet distant RMI.</b>
 *
 * <p>Simple <b>adaptateur</b> : pour chaque appel, il vérifie le jeton de session, délègue aux
 * gestionnaires, puis convertit le résultat en DTO. Aucune règle métier ici, aucun verrou :
 * la cohérence est assurée par {@link GestionnaireEncheres}.</p>
 *
 * <p>Elle n'hérite pas de {@code UnicastRemoteObject} : c'est {@code ServeurLiveBid} qui
 * l'exporte explicitement avec {@code UnicastRemoteObject.exportObject(...)}. Exporter
 * l'objet = ouvrir un port TCP et démarrer les threads RMI qui recevront les appels.</p>
 *
 * <p>Les exceptions métier déclarées (offre refusée, session invalide…) sont renvoyées au
 * client telles quelles par RMI.</p>
 */
public final class ServiceEncheresImpl implements ServiceEncheres {

    private static final Logger JOURNAL = Logger.getLogger(ServiceEncheresImpl.class.getName());

    private final GestionnaireEncheres encheres;
    private final GestionnaireSessions sessions;
    private final Clock horloge;

    private final String instanceServeur;

    /**
     * @param instanceServeur identifiant de ce démarrage du serveur, transmis aux clients à la
     *                        connexion (voir {@link InfosSession#instanceServeur()})
     */
    public ServiceEncheresImpl(GestionnaireEncheres encheres, GestionnaireSessions sessions, Clock horloge,
                               String instanceServeur) {
        this.encheres = Objects.requireNonNull(encheres, "encheres");
        this.sessions = Objects.requireNonNull(sessions, "sessions");
        this.horloge = Objects.requireNonNull(horloge, "horloge");
        this.instanceServeur = Objects.requireNonNull(instanceServeur, "instanceServeur");
    }

    @Override
    public InfosSession connecter(String pseudo) throws ValidationException, PseudoDejaUtiliseException {
        String jeton = sessions.ouvrirSession(pseudo);
        JOURNAL.info(() -> "Connexion de « " + pseudo + " » depuis " + origine());
        return new InfosSession(jeton, pseudo, horloge.millis(), instanceServeur);
    }

    @Override
    public void signalerPresence(String jeton) throws SessionInvalideException {
        sessions.verifier(jeton);
    }

    @Override
    public void deconnecter(String jeton) {
        sessions.fermerSession(jeton);
    }

    @Override
    public DetailsEnchere creerEnchere(String jeton, DemandeNouvelleEnchere demande)
            throws SessionInvalideException, ValidationException {
        String vendeur = sessions.verifier(jeton);
        EtatEnchere etat = encheres.creerEnchere(vendeur, demande);
        JOURNAL.info(() -> "Enchère n°" + etat.id() + " « " + etat.titre() + " » créée par " + vendeur);
        return ConvertisseurDto.details(etat, horloge.millis(), vendeur);
    }

    @Override
    public List<ResumeEnchere> listerEncheres(String jeton) throws SessionInvalideException {
        sessions.verifier(jeton);
        return encheres.listerEncheres().stream().map(ConvertisseurDto::resume).toList();
    }

    @Override
    public DetailsEnchere consulterEnchere(String jeton, long idEnchere)
            throws SessionInvalideException, EnchereIntrouvableException {
        String demandeur = sessions.verifier(jeton);
        return ConvertisseurDto.details(encheres.consulterEnchere(idEnchere), horloge.millis(), demandeur);
    }

    @Override
    public RecuOffre placerOffre(String jeton, long idEnchere, BigDecimal montant)
            throws SessionInvalideException, EnchereIntrouvableException, OffreRefuseeException {
        String encherisseur = sessions.verifier(jeton);
        try {
            List<ResultatOffre> resultats = encheres.placerOffreAvecReponses(encherisseur, idEnchere, montant);
            EtatEnchere fin = resultats.getLast().apres(); // état après les éventuelles réponses automatiques
            boolean prolongee = resultats.stream().anyMatch(ResultatOffre::prolongee);
            JOURNAL.info(() -> "Offre acceptée : " + encherisseur + " → " + montant + " TND sur n°" + idEnchere
                    + (prolongee ? " (prolongée)" : "")
                    + (resultats.size() > 1 ? " — " + (resultats.size() - 1) + " réponse(s) automatique(s), meneur "
                            + fin.meneur() + " à " + fin.prixActuel() : "")
                    + " depuis " + origine());
            return new RecuOffre(idEnchere, montant, fin.fin(), prolongee, fin.version(), horloge.millis(),
                    fin.meneur(), fin.prixActuel());
        } catch (OffreRefuseeException e) {
            JOURNAL.info(() -> "Offre refusée : " + encherisseur + " → " + montant + " TND sur n°" + idEnchere
                    + " (" + e.getRaison() + ")");
            throw e;
        }
    }

    @Override
    public RecuEnchereAuto definirEnchereAuto(String jeton, long idEnchere, BigDecimal maximum)
            throws SessionInvalideException, EnchereIntrouvableException, OffreRefuseeException {
        String pseudo = sessions.verifier(jeton);
        EtatEnchere apres = encheres.definirEnchereAuto(pseudo, idEnchere, maximum);
        // Le maximum est secret : il n'apparaît pas dans le journal
        JOURNAL.info(() -> "Enchère automatique activée par " + pseudo + " sur n°" + idEnchere
                + " — meneur " + apres.meneur() + " à " + apres.prixActuel());
        return new RecuEnchereAuto(idEnchere, maximum, apres.meneur(), apres.prixActuel(), apres.version(),
                horloge.millis());
    }

    /** Adresse du client qui a fait l'appel RMI en cours (utile dans les journaux et la démo). */
    private static String origine() {
        try {
            return RemoteServer.getClientHost();
        } catch (ServerNotActiveException e) {
            return "appel local";
        }
    }
}

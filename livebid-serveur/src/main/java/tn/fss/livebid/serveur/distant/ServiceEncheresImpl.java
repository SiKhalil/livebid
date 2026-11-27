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

    public ServiceEncheresImpl(GestionnaireEncheres encheres, GestionnaireSessions sessions, Clock horloge) {
        this.encheres = Objects.requireNonNull(encheres, "encheres");
        this.sessions = Objects.requireNonNull(sessions, "sessions");
        this.horloge = Objects.requireNonNull(horloge, "horloge");
    }

    @Override
    public InfosSession connecter(String pseudo) throws ValidationException, PseudoDejaUtiliseException {
        String jeton = sessions.ouvrirSession(pseudo);
        JOURNAL.info(() -> "Connexion de « " + pseudo + " » depuis " + origine());
        return new InfosSession(jeton, pseudo, horloge.millis());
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
        return ConvertisseurDto.details(etat, horloge.millis());
    }

    @Override
    public List<ResumeEnchere> listerEncheres(String jeton) throws SessionInvalideException {
        sessions.verifier(jeton);
        return encheres.listerEncheres().stream().map(ConvertisseurDto::resume).toList();
    }

    @Override
    public DetailsEnchere consulterEnchere(String jeton, long idEnchere)
            throws SessionInvalideException, EnchereIntrouvableException {
        sessions.verifier(jeton);
        return ConvertisseurDto.details(encheres.consulterEnchere(idEnchere), horloge.millis());
    }

    @Override
    public RecuOffre placerOffre(String jeton, long idEnchere, BigDecimal montant)
            throws SessionInvalideException, EnchereIntrouvableException, OffreRefuseeException {
        String encherisseur = sessions.verifier(jeton);
        try {
            ResultatOffre r = encheres.placerOffre(encherisseur, idEnchere, montant);
            JOURNAL.info(() -> "Offre acceptée : " + encherisseur + " → " + montant + " TND sur n°" + idEnchere
                    + (r.prolongee() ? " (prolongée)" : "") + " depuis " + origine());
            return new RecuOffre(idEnchere, montant, r.apres().fin(), r.prolongee(), r.apres().version(),
                    horloge.millis());
        } catch (OffreRefuseeException e) {
            JOURNAL.info(() -> "Offre refusée : " + encherisseur + " → " + montant + " TND sur n°" + idEnchere
                    + " (" + e.getRaison() + ")");
            throw e;
        }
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

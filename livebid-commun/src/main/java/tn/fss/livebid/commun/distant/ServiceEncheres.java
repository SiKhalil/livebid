package tn.fss.livebid.commun.distant;

import java.math.BigDecimal;
import java.rmi.Remote;
import java.rmi.RemoteException;
import java.util.List;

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

/**
 * <b>Interface distante RMI</b> : le contrat entre les clients et le serveur LiveBid.
 *
 * <h2>Ce qu'il faut savoir</h2>
 * <ul>
 *   <li>Elle étend {@link Remote} : ses méthodes peuvent être appelées depuis une autre JVM.</li>
 *   <li>Chaque méthode déclare {@link RemoteException} : un appel réseau peut toujours
 *       échouer (serveur arrêté, câble débranché…). Les autres exceptions sont des
 *       <b>refus métier</b> (offre trop basse, session expirée…), transportées par RMI
 *       jusqu'au client.</li>
 *   <li>Côté client, on manipule un <b>stub</b> (proxy généré automatiquement) qui
 *       implémente cette interface : il sérialise les paramètres, les envoie au serveur,
 *       attend la réponse et la désérialise.</li>
 *   <li>Le serveur publie son objet dans le <b>registre RMI</b> sous le nom
 *       {@link #NOM_SERVICE} ; le client l'y retrouve par {@code lookup}.</li>
 *   <li>Chaque appel est traité côté serveur sur un thread RMI : plusieurs appels peuvent
 *       s'exécuter <b>en même temps</b>. L'implémentation doit donc être thread-safe.</li>
 * </ul>
 *
 * <p>Toutes les méthodes sauf {@link #connecter} exigent le jeton reçu à la connexion.</p>
 */
public interface ServiceEncheres extends Remote {

    /** Nom sous lequel le service est enregistré dans le registre RMI. */
    String NOM_SERVICE = "LiveBidService";

    /** Port par défaut du registre RMI. */
    int PORT_REGISTRE_DEFAUT = 1099;

    /**
     * Ouvre une session.
     *
     * @param pseudo 3 à 20 caractères : lettres, chiffres ou {@code _}
     * @return le jeton de session et l'heure du serveur
     */
    InfosSession connecter(String pseudo)
            throws RemoteException, ValidationException, PseudoDejaUtiliseException;

    /**
     * Signe de vie (« battement de cœur »), envoyé régulièrement par le client.
     * Une session sans signe de vie pendant 30 s expire.
     */
    void signalerPresence(String jeton) throws RemoteException, SessionInvalideException;

    /** Ferme la session. Sans effet si le jeton est déjà inconnu. */
    void deconnecter(String jeton) throws RemoteException;

    /** Crée et ouvre une enchère dont l'utilisateur connecté est le vendeur. */
    DetailsEnchere creerEnchere(String jeton, DemandeNouvelleEnchere demande)
            throws RemoteException, SessionInvalideException, ValidationException;

    /** Toutes les enchères (ouvertes et closes), triées par identifiant. */
    List<ResumeEnchere> listerEncheres(String jeton)
            throws RemoteException, SessionInvalideException;

    /** Détail d'une enchère, avec l'historique des offres. */
    DetailsEnchere consulterEnchere(String jeton, long idEnchere)
            throws RemoteException, SessionInvalideException, EnchereIntrouvableException;

    /**
     * Propose une offre. Appel <b>synchrone</b> : le client reçoit immédiatement soit un
     * reçu (offre acceptée), soit une {@link OffreRefuseeException} avec la raison et le
     * nouveau minimum.
     */
    RecuOffre placerOffre(String jeton, long idEnchere, BigDecimal montant)
            throws RemoteException, SessionInvalideException, EnchereIntrouvableException,
                   OffreRefuseeException;

    /**
     * Active (ou relève) une <b>enchère automatique</b> : le serveur enchérira pour l'utilisateur
     * du minimum nécessaire, chaque fois qu'il est dépassé, sans jamais dépasser ce maximum.
     * Le maximum reste secret. Si l'utilisateur n'est pas en tête, le serveur enchérit
     * immédiatement pour lui.
     *
     * @param maximum montant maximum que l'utilisateur accepte de payer
     */
    RecuEnchereAuto definirEnchereAuto(String jeton, long idEnchere, BigDecimal maximum)
            throws RemoteException, SessionInvalideException, EnchereIntrouvableException,
                   OffreRefuseeException;
}

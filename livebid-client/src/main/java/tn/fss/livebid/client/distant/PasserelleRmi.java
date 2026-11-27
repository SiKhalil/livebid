package tn.fss.livebid.client.distant;

import java.math.BigDecimal;
import java.rmi.NotBoundException;
import java.rmi.RemoteException;
import java.rmi.registry.LocateRegistry;
import java.rmi.registry.Registry;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;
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

/**
 * Accès RMI côté client : le <b>seul</b> endroit du client qui connaît RMI.
 *
 * <ul>
 *   <li>{@link #connecter} interroge le <b>registre RMI</b> ({@code lookup}) et récupère le
 *       <b>stub</b>, puis ouvre une session.</li>
 *   <li>Chaque appel transforme une {@link RemoteException} (panne technique) en
 *       {@link ServeurIndisponibleException} ; les refus métier passent tels quels.</li>
 *   <li>Après la connexion, un thread démon envoie un <b>signe de vie</b> toutes les 10 s,
 *       pour que la session n'expire pas (le serveur l'expire après 30 s de silence).</li>
 * </ul>
 *
 * <p><b>Attention :</b> chaque méthode fait un appel réseau bloquant. L'IHM (phase 4) ne
 * devra jamais l'appeler depuis le thread JavaFX.</p>
 */
public final class PasserelleRmi implements AutoCloseable {

    private static final Logger JOURNAL = Logger.getLogger(PasserelleRmi.class.getName());
    private static final long PERIODE_PRESENCE_S = 10;

    private final String hote;
    private final int port;
    private final ScheduledExecutorService presence = Executors.newSingleThreadScheduledExecutor(tache -> {
        Thread thread = new Thread(tache, "livebid-presence");
        thread.setDaemon(true);
        return thread;
    });

    private volatile ServiceEncheres service;
    private volatile String jeton;

    public PasserelleRmi(String hote, int port) {
        this.hote = hote;
        this.port = port;
    }

    /** Trouve le service dans le registre RMI et ouvre une session. */
    public InfosSession connecter(String pseudo)
            throws ServeurIndisponibleException, ValidationException, PseudoDejaUtiliseException {
        try {
            Registry registre = LocateRegistry.getRegistry(hote, port);
            ServiceEncheres stub = (ServiceEncheres) registre.lookup(ServiceEncheres.NOM_SERVICE);
            InfosSession session = stub.connecter(pseudo);
            this.service = stub;
            this.jeton = session.jeton();
            presence.scheduleAtFixedRate(this::signalerPresence,
                    PERIODE_PRESENCE_S, PERIODE_PRESENCE_S, TimeUnit.SECONDS);
            return session;
        } catch (NotBoundException e) {
            throw new ServeurIndisponibleException("Le registre RMI de " + adresse()
                    + " ne contient pas le service « " + ServiceEncheres.NOM_SERVICE + " ».", e);
        } catch (RemoteException e) {
            throw indisponible(e);
        }
    }

    public List<ResumeEnchere> listerEncheres() throws ServeurIndisponibleException, SessionInvalideException {
        try {
            return service().listerEncheres(jeton);
        } catch (RemoteException e) {
            throw indisponible(e);
        }
    }

    public DetailsEnchere consulterEnchere(long idEnchere)
            throws ServeurIndisponibleException, SessionInvalideException, EnchereIntrouvableException {
        try {
            return service().consulterEnchere(jeton, idEnchere);
        } catch (RemoteException e) {
            throw indisponible(e);
        }
    }

    public DetailsEnchere creerEnchere(DemandeNouvelleEnchere demande)
            throws ServeurIndisponibleException, SessionInvalideException, ValidationException {
        try {
            return service().creerEnchere(jeton, demande);
        } catch (RemoteException e) {
            throw indisponible(e);
        }
    }

    public RecuOffre placerOffre(long idEnchere, BigDecimal montant) throws ServeurIndisponibleException,
            SessionInvalideException, EnchereIntrouvableException, OffreRefuseeException {
        try {
            return service().placerOffre(jeton, idEnchere, montant);
        } catch (RemoteException e) {
            throw indisponible(e);
        }
    }

    /** Ferme la session (au mieux : si le serveur est injoignable, elle expirera seule). */
    @Override
    public void close() {
        presence.shutdownNow();
        ServiceEncheres s = service;
        if (s != null && jeton != null) {
            try {
                s.deconnecter(jeton);
            } catch (RemoteException e) {
                JOURNAL.fine(() -> "Déconnexion impossible, la session expirera seule : " + e.getMessage());
            }
        }
        service = null;
        jeton = null;
    }

    private void signalerPresence() {
        try {
            ServiceEncheres s = service;
            if (s != null) {
                s.signalerPresence(jeton);
            }
        } catch (RemoteException | SessionInvalideException e) {
            JOURNAL.log(Level.WARNING, "Signe de vie non transmis : " + e.getMessage());
        }
    }

    private ServiceEncheres service() throws ServeurIndisponibleException {
        ServiceEncheres s = service;
        if (s == null) {
            throw new ServeurIndisponibleException("Non connecté au serveur.", null);
        }
        return s;
    }

    private ServeurIndisponibleException indisponible(RemoteException e) {
        return new ServeurIndisponibleException("Serveur LiveBid injoignable à " + adresse()
                + " (" + e.getClass().getSimpleName() + ").", e);
    }

    private String adresse() {
        return hote + ":" + port;
    }
}

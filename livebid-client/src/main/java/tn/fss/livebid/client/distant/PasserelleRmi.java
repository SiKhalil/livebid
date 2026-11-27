package tn.fss.livebid.client.distant;

import java.math.BigDecimal;
import java.rmi.NotBoundException;
import java.rmi.RemoteException;
import java.rmi.registry.LocateRegistry;
import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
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

/**
 * Accès RMI côté client : le <b>seul</b> endroit du client qui connaît RMI.
 *
 * <ul>
 *   <li>{@link #connecter} interroge le <b>registre RMI</b> ({@code lookup}) et récupère le
 *       <b>stub</b>, puis ouvre une session.</li>
 *   <li>Chaque appel transforme une {@link RemoteException} (panne technique) en
 *       {@link ServeurIndisponibleException} ; les refus métier passent tels quels.</li>
 *   <li>Après la connexion, un thread démon envoie un <b>signe de vie</b> à intervalle régulier.
 *       Il sert aussi de <b>détecteur de pannes</b> (voir {@link EcouteurPresence}).</li>
 * </ul>
 *
 * <h2>Détection des pannes par le signe de vie</h2>
 * <ul>
 *   <li>Le signe de vie échoue → serveur <b>injoignable</b> (arrêté, réseau coupé).</li>
 *   <li>Il réussit de nouveau → serveur <b>de nouveau joignable</b>.</li>
 *   <li>Si le serveur a <b>redémarré</b>, l'ancien stub ne fonctionne plus (l'objet distant
 *       qu'il désigne n'existe plus) : on refait un {@code lookup} dans le registre. Le nouveau
 *       serveur ne connaît pas notre jeton (son état était en mémoire) → <b>session perdue</b> :
 *       l'utilisateur doit se reconnecter.</li>
 * </ul>
 *
 * <p><b>Attention :</b> chaque méthode fait un appel réseau bloquant. L'IHM ne l'appelle jamais
 * depuis le thread JavaFX.</p>
 */
public final class PasserelleRmi implements AutoCloseable {

    private static final Logger JOURNAL = Logger.getLogger(PasserelleRmi.class.getName());

    static {
        // Délai maximal d'attente d'une RÉPONSE RMI (par défaut : infini). Sans lui, un serveur
        // bloqué (et non arrêté) immobiliserait le thread appelant pour toujours.
        System.getProperties().putIfAbsent("sun.rmi.transport.tcp.responseTimeout", "15000");
    }

    /** Ce que le détecteur de pannes signale. Appelé sur le thread du signe de vie. */
    public interface EcouteurPresence {
        /** Le serveur ne répond plus ({@code false}) ou répond de nouveau ({@code true}). */
        void serveurJoignable(boolean joignable);

        /** Le serveur ne reconnaît plus la session (redémarrage, ou expiration). */
        void sessionPerdue();
    }

    private static final EcouteurPresence AUCUN_ECOUTEUR = new EcouteurPresence() {
        @Override
        public void serveurJoignable(boolean joignable) {
        }

        @Override
        public void sessionPerdue() {
        }
    };

    private final String hote;
    private final int port;
    private final Duration periodePresence;
    private final ScheduledExecutorService presence = Executors.newSingleThreadScheduledExecutor(tache -> {
        Thread thread = new Thread(tache, "livebid-presence");
        thread.setDaemon(true);
        return thread;
    });

    private volatile ScheduledFuture<?> signesDeVie;
    private volatile ServiceEncheres service;
    private volatile String jeton;
    private volatile EcouteurPresence ecouteur = AUCUN_ECOUTEUR;
    private volatile boolean joignable = true;

    public PasserelleRmi(String hote, int port) {
        this(hote, port, Duration.ofSeconds(10));
    }

    /** @param periodePresence intervalle entre deux signes de vie (le serveur expire après 30 s) */
    public PasserelleRmi(String hote, int port, Duration periodePresence) {
        this.hote = hote;
        this.port = port;
        this.periodePresence = periodePresence;
    }

    public void setEcouteurPresence(EcouteurPresence ecouteur) {
        this.ecouteur = Objects.requireNonNull(ecouteur);
    }

    /** Trouve le service dans le registre RMI et ouvre une session. */
    public InfosSession connecter(String pseudo)
            throws ServeurIndisponibleException, ValidationException, PseudoDejaUtiliseException {
        try {
            ServiceEncheres stub = chercherService();
            InfosSession session = stub.connecter(pseudo);
            this.service = stub;
            this.jeton = session.jeton();
            this.joignable = true;
            arreterSignesDeVie(); // reconnexion après une session perdue : on repart de zéro
            long periode = periodePresence.toMillis();
            signesDeVie = presence.scheduleWithFixedDelay(this::signalerPresence, periode, periode,
                    TimeUnit.MILLISECONDS);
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

    public RecuEnchereAuto definirEnchereAuto(long idEnchere, BigDecimal maximum) throws ServeurIndisponibleException,
            SessionInvalideException, EnchereIntrouvableException, OffreRefuseeException {
        try {
            return service().definirEnchereAuto(jeton, idEnchere, maximum);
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

    // ------------------------------------------------------------ détecteur de pannes

    private void signalerPresence() {
        ServiceEncheres actuel = service;
        if (actuel == null) {
            return;
        }
        try {
            verifier(actuel);
        } catch (RemoteException panne) {
            // L'ancien stub ne marche plus : serveur arrêté… ou redémarré (nouvel objet distant).
            try {
                ServiceEncheres frais = chercherService();
                verifier(frais);
                service = frais;
            } catch (RemoteException | NotBoundException toujoursEnPanne) {
                changerJoignable(false);
            }
        }
    }

    /** Envoie un signe de vie ; signale « joignable » ou « session perdue » selon la réponse. */
    private void verifier(ServiceEncheres s) throws RemoteException {
        try {
            s.signalerPresence(jeton);
            changerJoignable(true);
        } catch (SessionInvalideException e) {
            changerJoignable(true);
            arreterSignesDeVie();     // inutile de continuer : il faut se reconnecter
            ecouteur.sessionPerdue();
        }
    }

    private void arreterSignesDeVie() {
        ScheduledFuture<?> tache = signesDeVie;
        if (tache != null) {
            tache.cancel(false);
            signesDeVie = null;
        }
    }

    private void changerJoignable(boolean nouveau) {
        if (joignable != nouveau) {
            joignable = nouveau;
            JOURNAL.info(() -> "Serveur " + adresse() + (nouveau ? " de nouveau joignable" : " injoignable"));
            ecouteur.serveurJoignable(nouveau);
        }
    }

    // ------------------------------------------------------------ outils

    private ServiceEncheres chercherService() throws RemoteException, NotBoundException {
        return (ServiceEncheres) LocateRegistry.getRegistry(hote, port).lookup(ServiceEncheres.NOM_SERVICE);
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

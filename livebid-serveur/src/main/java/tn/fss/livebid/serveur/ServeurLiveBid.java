package tn.fss.livebid.serveur;

import java.rmi.NoSuchObjectException;
import java.rmi.NotBoundException;
import java.rmi.RemoteException;
import java.rmi.registry.LocateRegistry;
import java.rmi.registry.Registry;
import java.rmi.server.UnicastRemoteObject;
import java.time.Clock;
import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.logging.Logger;

import javax.naming.NamingException;

import tn.fss.livebid.commun.distant.ServiceEncheres;
import tn.fss.livebid.commun.messagerie.LocalisateurJndi;
import tn.fss.livebid.serveur.config.ConfigServeur;
import tn.fss.livebid.serveur.distant.ServiceEncheresImpl;
import tn.fss.livebid.serveur.messagerie.PublicateurEvenements;
import tn.fss.livebid.serveur.messagerie.PublicateurJms;
import tn.fss.livebid.serveur.service.GestionnaireEncheres;
import tn.fss.livebid.serveur.service.GestionnaireSessions;
import tn.fss.livebid.serveur.service.MinuterieServeur;

/**
 * Point d'entrée du serveur LiveBid : assemble les composants et les démarre dans l'ordre.
 *
 * <h2>Démarrage</h2>
 * <ol>
 *   <li>création des gestionnaires (enchères, sessions) ;</li>
 *   <li><b>export</b> de l'objet distant sur son port : RMI ouvre une socket serveur et
 *       produit un <b>stub</b>, le proxy que les clients utiliseront ;</li>
 *   <li>création du <b>registre RMI</b> dans cette JVM et enregistrement du stub sous le
 *       nom {@link ServiceEncheres#NOM_SERVICE} ;</li>
 *   <li>démarrage de la minuterie (clôtures, expiration des sessions).</li>
 * </ol>
 * <p>Le publicateur JMS est créé avant (dans {@link #main}) : il se connecte au broker sur son
 * propre thread, et le serveur RMI démarre même si le broker n'est pas encore lancé.</p>
 *
 * <p>Pas de {@code SecurityManager} : il a été retiré de Java (JDK 24+) et n'est utile que
 * pour télécharger du code distant, ce que LiveBid ne fait pas (les deux côtés ont le jar
 * {@code livebid-commun}).</p>
 */
public final class ServeurLiveBid implements AutoCloseable {

    private static final Logger JOURNAL = Logger.getLogger(ServeurLiveBid.class.getName());

    /**
     * Référence forte vers le serveur en cours d'exécution. Sans elle, le registre créé par
     * {@code createRegistry} pourrait être récupéré par le ramasse-miettes (piège RMI connu).
     */
    private static ServeurLiveBid enCours;

    private final ConfigServeur config;
    private final ServiceEncheresImpl service;
    private final MinuterieServeur minuterie;
    private Registry registre;

    /** Avec un identifiant d'instance tiré au hasard (tests). */
    public ServeurLiveBid(ConfigServeur config, Clock horloge, PublicateurEvenements publicateur) {
        this(config, horloge, publicateur, UUID.randomUUID().toString());
    }

    /**
     * @param instanceServeur identifiant de CE démarrage : il permet aux clients d'ignorer les
     *                        notifications persistantes laissées dans le broker par un démarrage
     *                        précédent (dont les enchères n'existent plus)
     */
    public ServeurLiveBid(ConfigServeur config, Clock horloge, PublicateurEvenements publicateur,
                          String instanceServeur) {
        this.config = config;
        GestionnaireEncheres encheres = new GestionnaireEncheres(horloge, config.parametres(), publicateur);
        GestionnaireSessions sessions = new GestionnaireSessions(horloge, config.expirationSession());
        this.service = new ServiceEncheresImpl(encheres, sessions, horloge, instanceServeur);
        this.minuterie = new MinuterieServeur(encheres, sessions, config.periodeCloture(), config.periodeSessions());
    }

    /** Exporte le service, crée le registre et y publie le stub. */
    public void demarrer() throws RemoteException {
        ServiceEncheres stub = (ServiceEncheres) UnicastRemoteObject.exportObject(service, config.portObjet());
        registre = LocateRegistry.createRegistry(config.portRegistre());
        registre.rebind(ServiceEncheres.NOM_SERVICE, stub);
        minuterie.demarrer();
        JOURNAL.info(() -> "Service « " + ServiceEncheres.NOM_SERVICE + " » publié dans le registre RMI (port "
                + config.portRegistre() + ")");
    }

    /** Arrêt propre : retire le service du registre et libère les ports. */
    @Override
    public void close() {
        minuterie.close();
        try {
            if (registre != null) {
                registre.unbind(ServiceEncheres.NOM_SERVICE);
            }
        } catch (RemoteException | NotBoundException e) {
            JOURNAL.fine(() -> "Désenregistrement ignoré : " + e.getMessage());
        }
        desexporter(service);
        desexporter(registre);
        JOURNAL.info("Serveur LiveBid arrêté.");
    }

    private static void desexporter(java.rmi.Remote objet) {
        if (objet == null) {
            return;
        }
        try {
            UnicastRemoteObject.unexportObject(objet, true);
        } catch (NoSuchObjectException e) {
            // déjà désexporté : rien à faire
        }
    }

    public static void main(String[] args) {
        ConfigServeur config = ConfigServeur.depuisProprietesSysteme();
        Clock horloge = Clock.systemUTC();
        String instance = UUID.randomUUID().toString(); // identifie ce démarrage du serveur

        // JMS : le broker est trouvé par JNDI (jndi.properties). -Dlivebid.jms=false pour s'en passer.
        PublicateurJms publicateurJms = null;
        PublicateurEvenements publicateur = PublicateurEvenements.AUCUN;
        if (Boolean.parseBoolean(System.getProperty("livebid.jms", "true"))) {
            try {
                publicateurJms = new PublicateurJms(new LocalisateurJndi(), horloge, Duration.ofSeconds(5), instance);
                publicateur = publicateurJms;
            } catch (NamingException e) {
                System.err.println("Configuration JNDI invalide (jndi.properties) : " + e.getMessage());
                System.exit(1);
            }
        } else {
            JOURNAL.warning("JMS désactivé (-Dlivebid.jms=false) : aucun événement ne sera diffusé.");
        }

        ServeurLiveBid serveur = new ServeurLiveBid(config, horloge, publicateur, instance);
        try {
            serveur.demarrer();
        } catch (RemoteException e) {
            System.err.println("Impossible de démarrer le serveur RMI (port " + config.portRegistre()
                    + " ou " + config.portObjet() + " déjà utilisé ?) : " + e.getMessage());
            System.exit(1);
        }
        enCours = serveur;
        CountDownLatch arrete = new CountDownLatch(1);
        PublicateurJms aFermer = publicateurJms;
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            serveur.close();       // d'abord : plus aucun nouvel appel RMI
            if (aFermer != null) {
                aFermer.close();   // ensuite : envoyer ce qui reste, fermer la connexion JMS
            }
            arrete.countDown();
        }, "livebid-arret"));
        System.out.println("Serveur LiveBid prêt — registre RMI sur le port " + config.portRegistre()
                + ". Ctrl+C pour arrêter.");
        // On bloque main jusqu'à l'arrêt (Ctrl+C). Sans cela, certains lanceurs (dont
        // « mvn exec:java ») terminent la JVM dès que main se termine, ce qui tuerait RMI.
        try {
            arrete.await();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}

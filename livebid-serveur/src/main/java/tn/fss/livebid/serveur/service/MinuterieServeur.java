package tn.fss.livebid.serveur.service;

import java.time.Duration;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Tâches périodiques du serveur, sur <b>un seul thread</b> dédié :
 * <ul>
 *   <li>toutes les 500 ms : clôture des enchères dont l'échéance est passée ;</li>
 *   <li>toutes les 5 s : expiration des sessions sans signe de vie.</li>
 * </ul>
 *
 * <p>La justesse ne dépend pas de la précision de cette minuterie : chaque offre vérifie
 * elle-même l'échéance sous le verrou. La minuterie sert seulement à <b>annoncer</b> la
 * clôture et à désigner le gagnant.</p>
 *
 * <p>Piège classique : si une tâche planifiée lève une exception, l'exécuteur
 * <b>annule silencieusement toutes ses exécutions suivantes</b>. Chaque tâche est donc
 * protégée par un try/catch qui journalise l'erreur et laisse la minuterie continuer.</p>
 */
public final class MinuterieServeur implements AutoCloseable {

    private static final Logger JOURNAL = Logger.getLogger(MinuterieServeur.class.getName());

    private final GestionnaireEncheres encheres;
    private final GestionnaireSessions sessions;
    private final Duration periodeCloture;
    private final Duration periodeSessions;
    private final ScheduledExecutorService executeur = Executors.newSingleThreadScheduledExecutor(tache -> {
        Thread thread = new Thread(tache, "livebid-minuterie");
        thread.setDaemon(true); // n'empêche pas la JVM de s'arrêter
        return thread;
    });

    public MinuterieServeur(GestionnaireEncheres encheres, GestionnaireSessions sessions,
                            Duration periodeCloture, Duration periodeSessions) {
        this.encheres = encheres;
        this.sessions = sessions;
        this.periodeCloture = periodeCloture;
        this.periodeSessions = periodeSessions;
    }

    public void demarrer() {
        executeur.scheduleAtFixedRate(() -> proteger("clôture", () -> {
            int closes = encheres.cloturerEncheresExpirees();
            if (closes > 0) {
                JOURNAL.info(() -> closes + " enchère(s) close(s)");
            }
        }), periodeCloture.toMillis(), periodeCloture.toMillis(), TimeUnit.MILLISECONDS);

        executeur.scheduleAtFixedRate(() -> proteger("sessions", () -> {
            int expirees = sessions.expirerSessionsInactives();
            if (expirees > 0) {
                JOURNAL.info(() -> expirees + " session(s) expirée(s)");
            }
        }), periodeSessions.toMillis(), periodeSessions.toMillis(), TimeUnit.MILLISECONDS);
    }

    @Override
    public void close() {
        executeur.shutdownNow();
    }

    private static void proteger(String nom, Runnable tache) {
        try {
            tache.run();
        } catch (RuntimeException e) {
            JOURNAL.log(Level.SEVERE, "Erreur dans la tâche périodique « " + nom + " »", e);
        }
    }
}

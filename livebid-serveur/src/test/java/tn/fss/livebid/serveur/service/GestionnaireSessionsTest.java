package tn.fss.livebid.serveur.service;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;

import tn.fss.livebid.commun.exception.PseudoDejaUtiliseException;
import tn.fss.livebid.commun.exception.SessionInvalideException;
import tn.fss.livebid.commun.exception.ValidationException;
import tn.fss.livebid.serveur.support.HorlogeManuelle;

/** Sessions : pseudo unique, expiration après 30 s sans signe de vie, connexions simultanées. */
class GestionnaireSessionsTest {

    private HorlogeManuelle horloge;
    private GestionnaireSessions sessions;

    @BeforeEach
    void preparer() {
        horloge = new HorlogeManuelle(1_000_000);
        sessions = new GestionnaireSessions(horloge, Duration.ofSeconds(30));
    }

    @Test
    @DisplayName("Pseudos invalides refusés")
    void pseudosInvalides() {
        for (String pseudo : new String[] {null, "", "ab", "nom avec espace", "é_accent", "x".repeat(21)}) {
            assertThrows(ValidationException.class, () -> sessions.ouvrirSession(pseudo), String.valueOf(pseudo));
        }
    }

    @Test
    @DisplayName("Un pseudo déjà connecté est refusé")
    void pseudoUnique() throws Exception {
        sessions.ouvrirSession("alice");
        assertThrows(PseudoDejaUtiliseException.class, () -> sessions.ouvrirSession("alice"));
    }

    @Test
    @DisplayName("Le jeton identifie l'utilisateur ; un jeton inconnu est refusé")
    void verificationDuJeton() throws Exception {
        String jeton = sessions.ouvrirSession("alice");
        assertEquals("alice", sessions.verifier(jeton));
        assertThrows(SessionInvalideException.class, () -> sessions.verifier("jeton-invente"));
        assertThrows(SessionInvalideException.class, () -> sessions.verifier(null));
    }

    @Test
    @DisplayName("Sans signe de vie pendant plus de 30 s, la session expire et le pseudo se libère")
    void expiration() throws Exception {
        String ancien = sessions.ouvrirSession("alice");
        horloge.avancerSecondes(31);
        assertEquals(1, sessions.expirerSessionsInactives());
        assertThrows(SessionInvalideException.class, () -> sessions.verifier(ancien));
        assertDoesNotThrow(() -> sessions.ouvrirSession("alice"));
    }

    @Test
    @DisplayName("Chaque appel compte comme signe de vie : la session reste active")
    void signeDeVie() throws Exception {
        String jeton = sessions.ouvrirSession("alice");
        for (int i = 0; i < 5; i++) {
            horloge.avancerSecondes(20);
            sessions.verifier(jeton);
        }
        assertEquals(0, sessions.expirerSessionsInactives());
        assertEquals("alice", sessions.verifier(jeton));
    }

    @Test
    @DisplayName("Une session expirée peut être reprise même avant le passage de la minuterie")
    void repriseApresExpiration() throws Exception {
        String ancien = sessions.ouvrirSession("alice");
        horloge.avancerSecondes(31);
        String nouveau = sessions.ouvrirSession("alice"); // l'ancienne n'a pas encore été nettoyée
        assertThrows(SessionInvalideException.class, () -> sessions.verifier(ancien));
        assertEquals("alice", sessions.verifier(nouveau));
        assertEquals(1, sessions.nombreSessions());
    }

    @Test
    @DisplayName("Déconnexion : le jeton n'est plus valable et le pseudo se libère")
    void deconnexion() throws Exception {
        String jeton = sessions.ouvrirSession("alice");
        sessions.fermerSession(jeton);
        assertThrows(SessionInvalideException.class, () -> sessions.verifier(jeton));
        assertDoesNotThrow(() -> sessions.ouvrirSession("alice"));
    }

    @RepeatedTest(20)
    @DisplayName("30 connexions simultanées avec le même pseudo : une seule réussit")
    void connexionsSimultanees() throws Exception {
        int nombre = 30;
        ExecutorService pool = Executors.newFixedThreadPool(nombre);
        CountDownLatch partez = new CountDownLatch(1);
        List<Future<Boolean>> futurs = new ArrayList<>();
        try {
            for (int i = 0; i < nombre; i++) {
                futurs.add(pool.submit(() -> {
                    partez.await();
                    try {
                        sessions.ouvrirSession("alice");
                        return true;
                    } catch (PseudoDejaUtiliseException e) {
                        return false;
                    }
                }));
            }
            partez.countDown();
            int reussites = 0;
            for (Future<Boolean> f : futurs) {
                if (f.get(10, TimeUnit.SECONDS)) {
                    reussites++;
                }
            }
            assertEquals(1, reussites);
            assertEquals(1, sessions.nombreSessions());
        } finally {
            pool.shutdownNow();
        }
    }
}

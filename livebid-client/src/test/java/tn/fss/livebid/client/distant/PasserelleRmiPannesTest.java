package tn.fss.livebid.client.distant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.math.BigDecimal;
import java.net.ServerSocket;
import java.rmi.NoSuchObjectException;
import java.rmi.registry.LocateRegistry;
import java.rmi.registry.Registry;
import java.rmi.server.UnicastRemoteObject;
import java.time.Duration;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import tn.fss.livebid.commun.distant.ServiceEncheres;
import tn.fss.livebid.commun.dto.DemandeNouvelleEnchere;
import tn.fss.livebid.commun.dto.DetailsEnchere;
import tn.fss.livebid.commun.dto.InfosSession;
import tn.fss.livebid.commun.dto.RecuEnchereAuto;
import tn.fss.livebid.commun.dto.RecuOffre;
import tn.fss.livebid.commun.dto.ResumeEnchere;
import tn.fss.livebid.commun.exception.SessionInvalideException;

/**
 * Détection des pannes par le signe de vie, face à un <b>faux serveur RMI</b> que le test
 * arrête et relance à volonté (vrai registre, vrais appels réseau).
 */
class PasserelleRmiPannesTest {

    /** Faux serveur : ne sait que gérer des sessions. */
    static final class ServiceFactice implements ServiceEncheres {
        final Set<String> jetons = ConcurrentHashMap.newKeySet();

        @Override
        public InfosSession connecter(String pseudo) {
            String jeton = UUID.randomUUID().toString();
            jetons.add(jeton);
            return new InfosSession(jeton, pseudo, System.currentTimeMillis(), "instance-factice");
        }

        @Override
        public void signalerPresence(String jeton) throws SessionInvalideException {
            if (!jetons.contains(jeton)) {
                throw new SessionInvalideException();
            }
        }

        @Override
        public void deconnecter(String jeton) {
            jetons.remove(jeton);
        }

        @Override
        public DetailsEnchere creerEnchere(String jeton, DemandeNouvelleEnchere demande) {
            throw new UnsupportedOperationException();
        }

        @Override
        public List<ResumeEnchere> listerEncheres(String jeton) {
            return List.of();
        }

        @Override
        public DetailsEnchere consulterEnchere(String jeton, long idEnchere) {
            throw new UnsupportedOperationException();
        }

        @Override
        public RecuOffre placerOffre(String jeton, long idEnchere, BigDecimal montant) {
            throw new UnsupportedOperationException();
        }

        @Override
        public RecuEnchereAuto definirEnchereAuto(String jeton, long idEnchere, BigDecimal maximum) {
            throw new UnsupportedOperationException();
        }
    }

    private int port;
    private Registry registre;
    private ServiceFactice service;
    private PasserelleRmi passerelle;
    private final BlockingQueue<String> signaux = new LinkedBlockingQueue<>();

    @BeforeEach
    void preparer() throws Exception {
        try (ServerSocket socket = new ServerSocket(0)) {
            port = socket.getLocalPort();
        }
        demarrerServeur(new ServiceFactice());
        passerelle = new PasserelleRmi("localhost", port, Duration.ofMillis(150));
        passerelle.setEcouteurPresence(new PasserelleRmi.EcouteurPresence() {
            @Override
            public void serveurJoignable(boolean joignable) {
                signaux.add(joignable ? "joignable" : "injoignable");
            }

            @Override
            public void sessionPerdue() {
                signaux.add("session-perdue");
            }
        });
        passerelle.connecter("alice");
    }

    @AfterEach
    void nettoyer() {
        passerelle.close();
        arreterServeur();
    }

    private void demarrerServeur(ServiceFactice nouveau) throws Exception {
        service = nouveau;
        registre = LocateRegistry.createRegistry(port);
        registre.rebind(ServiceEncheres.NOM_SERVICE, UnicastRemoteObject.exportObject(service, 0));
    }

    /** Simule l'arrêt du serveur : l'objet distant et le registre disparaissent du réseau. */
    private void arreterServeur() {
        try {
            UnicastRemoteObject.unexportObject(service, true);
        } catch (NoSuchObjectException dejaArrete) {
            // rien à faire
        }
        try {
            UnicastRemoteObject.unexportObject(registre, true);
        } catch (NoSuchObjectException dejaArrete) {
            // rien à faire
        }
    }

    private String prochainSignal() throws InterruptedException {
        String signal = signaux.poll(5, TimeUnit.SECONDS);
        return signal == null ? "aucun signal" : signal;
    }

    @Test
    @DisplayName("Serveur arrêté → « injoignable » ; même serveur relancé → « joignable » (session conservée)")
    void arretPuisRetour() throws Exception {
        arreterServeur();
        assertEquals("injoignable", prochainSignal());

        demarrerServeur(service); // même état : la session d'alice existe toujours
        assertEquals("joignable", prochainSignal());
        // Le stub a été renouvelé par un nouveau lookup : les appels refonctionnent
        assertEquals(List.of(), passerelle.listerEncheres());
    }

    @Test
    @DisplayName("Serveur REDÉMARRÉ (état perdu) → « session perdue »")
    void redemarrage() throws Exception {
        arreterServeur();
        assertEquals("injoignable", prochainSignal());

        demarrerServeur(new ServiceFactice()); // nouveau serveur : il ne connaît pas notre jeton
        assertEquals("joignable", prochainSignal());
        assertEquals("session-perdue", prochainSignal());
    }

    @Test
    @DisplayName("Session expirée côté serveur, sans panne → « session perdue »")
    void sessionExpiree() throws Exception {
        service.jetons.clear(); // le serveur a oublié la session (expiration)
        assertEquals("session-perdue", prochainSignal());
    }

    @Test
    @DisplayName("Appel pendant la panne : ServeurIndisponibleException (pas de blocage)")
    void appelPendantLaPanne() {
        arreterServeur();
        assertThrows(ServeurIndisponibleException.class, () -> passerelle.listerEncheres());
    }
}

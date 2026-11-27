package tn.fss.livebid.serveur.distant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.lang.reflect.Proxy;
import java.math.BigDecimal;
import java.net.ServerSocket;
import java.rmi.RemoteException;
import java.rmi.registry.LocateRegistry;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import tn.fss.livebid.commun.distant.ServiceEncheres;
import tn.fss.livebid.commun.dto.DemandeNouvelleEnchere;
import tn.fss.livebid.commun.dto.DetailsEnchere;
import tn.fss.livebid.commun.dto.RecuOffre;
import tn.fss.livebid.commun.exception.OffreRefuseeException;
import tn.fss.livebid.commun.exception.PseudoDejaUtiliseException;
import tn.fss.livebid.commun.exception.RaisonRefus;
import tn.fss.livebid.commun.exception.SessionInvalideException;
import tn.fss.livebid.serveur.ServeurLiveBid;
import tn.fss.livebid.serveur.config.ConfigServeur;
import tn.fss.livebid.serveur.config.ParametresEncheres;
import tn.fss.livebid.serveur.messagerie.PublicateurEvenements;
import tn.fss.livebid.serveur.support.HorlogeManuelle;

/**
 * Test d'intégration <b>RMI réel</b> : un vrai registre, un vrai objet exporté, et des appels
 * qui passent par le réseau (boucle locale) via le stub — exactement comme un client distant.
 * Les paramètres, résultats et exceptions sont donc réellement sérialisés.
 */
class ServiceEncheresRmiTest {

    private HorlogeManuelle horloge;
    private ServeurLiveBid serveur;
    private ServiceEncheres stub;

    @BeforeEach
    void demarrerServeur() throws Exception {
        horloge = new HorlogeManuelle(System.currentTimeMillis());
        int portRegistre = portLibre();
        ConfigServeur config = new ConfigServeur(portRegistre, 0, ParametresEncheres.parDefaut(),
                Duration.ofSeconds(30), Duration.ofMillis(500), Duration.ofSeconds(5));
        serveur = new ServeurLiveBid(config, horloge, PublicateurEvenements.AUCUN);
        serveur.demarrer();
        // Côté « client » : lookup dans le registre, comme le fera PasserelleRmi
        stub = (ServiceEncheres) LocateRegistry.getRegistry("localhost", portRegistre)
                .lookup(ServiceEncheres.NOM_SERVICE);
    }

    @AfterEach
    void arreterServeur() {
        serveur.close();
    }

    private static int portLibre() throws IOException {
        try (ServerSocket socket = new ServerSocket(0)) {
            return socket.getLocalPort();
        }
    }

    private static DemandeNouvelleEnchere demande() {
        return new DemandeNouvelleEnchere("Vélo de route", "Taille M", new BigDecimal("100"),
                new BigDecimal("5"), null, 120);
    }

    @Test
    @DisplayName("Le client manipule un stub (proxy dynamique), pas l'objet du serveur")
    void cEstUnStub() {
        assertTrue(Proxy.isProxyClass(stub.getClass()), stub.getClass().getName());
        assertFalse(stub instanceof ServiceEncheresImpl);
    }

    @Test
    @DisplayName("Scénario complet via RMI : création, offres, refus transporté, historique")
    void scenarioComplet() throws Exception {
        String alice = stub.connecter("alice").jeton();
        String bob = stub.connecter("bob").jeton();
        String carol = stub.connecter("carol").jeton();

        DetailsEnchere creee = stub.creerEnchere(alice, demande());
        long id = creee.resume().id();
        assertEquals("alice", creee.resume().vendeur());

        RecuOffre recu = stub.placerOffre(bob, id, new BigDecimal("100"));
        assertEquals(2, recu.version());

        // L'exception métier traverse le réseau avec ses champs
        OffreRefuseeException refus = assertThrows(OffreRefuseeException.class,
                () -> stub.placerOffre(carol, id, new BigDecimal("104")));
        assertEquals(RaisonRefus.MONTANT_TROP_BAS, refus.getRaison());
        assertEquals(0, new BigDecimal("105").compareTo(refus.getMinimumProchaineOffre()));

        stub.placerOffre(carol, id, new BigDecimal("105"));

        DetailsEnchere details = stub.consulterEnchere(bob, id);
        assertEquals(2, details.offres().size());
        assertEquals("carol", details.resume().meneur());
        assertEquals(0, new BigDecimal("110").compareTo(details.resume().minimumProchaineOffre()));
        assertEquals(1, stub.listerEncheres(alice).size());
    }

    @Test
    @DisplayName("Pseudo déjà connecté : refus transporté par RMI")
    void pseudoDejaConnecte() throws Exception {
        stub.connecter("alice");
        assertThrows(PseudoDejaUtiliseException.class, () -> stub.connecter("alice"));
    }

    @Test
    @DisplayName("Jeton inventé ou session expirée : SessionInvalideException")
    void sessionInvalide() throws Exception {
        assertThrows(SessionInvalideException.class, () -> stub.listerEncheres("jeton-invente"));
        String jeton = stub.connecter("alice").jeton();
        horloge.avancerSecondes(31); // aucun signe de vie pendant 31 s
        assertThrows(SessionInvalideException.class, () -> stub.signalerPresence(jeton));
    }

    @Test
    @DisplayName("Enchère automatique via RMI : reçu « dépassé », maximum visible par son seul propriétaire")
    void enchereAutomatiqueViaRmi() throws Exception {
        String alice = stub.connecter("alice").jeton();
        String bob = stub.connecter("bob").jeton();
        String carol = stub.connecter("carol").jeton();
        long id = stub.creerEnchere(alice, demande()).resume().id();

        var recuAuto = stub.definirEnchereAuto(bob, id, new BigDecimal("300"));
        assertEquals("bob", recuAuto.meneur());

        // carol enchérit 150 : acceptée, mais aussitôt dépassée par l'automatique de bob
        RecuOffre recu = stub.placerOffre(carol, id, new BigDecimal("150"));
        assertEquals("bob", recu.meneur());
        assertEquals(0, new BigDecimal("155").compareTo(recu.prixActuel()));

        // Le maximum (300) est secret : seul bob le reçoit
        assertEquals(0, new BigDecimal("300").compareTo(stub.consulterEnchere(bob, id).monMaximumAuto()));
        assertNull(stub.consulterEnchere(carol, id).monMaximumAuto());
        assertNull(stub.consulterEnchere(alice, id).monMaximumAuto());
        assertTrue(stub.consulterEnchere(carol, id).offres().getLast().automatique());
    }

    @Test
    @DisplayName("Prix de réserve : jamais envoyé au client, seulement « atteint ou non »")
    void reserveSecrete() throws Exception {
        String alice = stub.connecter("alice").jeton();
        DetailsEnchere d = stub.creerEnchere(alice, new DemandeNouvelleEnchere("Montre", "",
                new BigDecimal("100"), new BigDecimal("5"), new BigDecimal("500"), 120));
        assertTrue(d.resume().avecReserve());
        assertFalse(d.resume().reserveAtteinte());
        assertNull(d.resume().prixActuel());
    }

    @Test
    @DisplayName("20 clients RMI envoient la même offre au même instant : une seule acceptée")
    void offresSimultaneesViaRmi() throws Exception {
        String vendeur = stub.connecter("vendeur").jeton();
        long id = stub.creerEnchere(vendeur, demande()).resume().id();
        int clients = 20;
        List<String> jetons = new ArrayList<>();
        for (int i = 0; i < clients; i++) {
            jetons.add(stub.connecter("client" + i).jeton());
        }

        ExecutorService pool = Executors.newFixedThreadPool(clients);
        CountDownLatch partez = new CountDownLatch(1);
        List<Future<Boolean>> futurs = new ArrayList<>();
        try {
            for (String jeton : jetons) {
                futurs.add(pool.submit(() -> {
                    partez.await();
                    try {
                        stub.placerOffre(jeton, id, new BigDecimal("100"));
                        return true;
                    } catch (OffreRefuseeException e) {
                        return false;
                    }
                }));
            }
            partez.countDown();
            int acceptees = 0;
            for (Future<Boolean> f : futurs) {
                if (f.get(20, TimeUnit.SECONDS)) {
                    acceptees++;
                }
            }
            assertEquals(1, acceptees);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    @DisplayName("Serveur arrêté : le client reçoit une RemoteException (panne technique)")
    void serveurArrete() throws Exception {
        String jeton = stub.connecter("alice").jeton();
        serveur.close();
        assertThrows(RemoteException.class, () -> stub.listerEncheres(jeton));
    }
}

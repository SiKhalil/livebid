package tn.fss.livebid.serveur.messagerie;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.math.BigDecimal;
import java.net.ServerSocket;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import jakarta.jms.Connection;
import jakarta.jms.MapMessage;
import jakarta.jms.MessageConsumer;
import jakarta.jms.Session;

import org.apache.activemq.broker.BrokerService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import tn.fss.livebid.commun.dto.DemandeNouvelleEnchere;
import tn.fss.livebid.commun.evenement.EvenementEnchere;
import tn.fss.livebid.commun.evenement.NotificationUtilisateur;
import tn.fss.livebid.commun.evenement.TypeEvenement;
import tn.fss.livebid.commun.evenement.TypeNotification;
import tn.fss.livebid.commun.messagerie.CodecMessages;
import tn.fss.livebid.commun.messagerie.LocalisateurJndi;
import tn.fss.livebid.serveur.config.ParametresEncheres;
import tn.fss.livebid.serveur.service.GestionnaireEncheres;
import tn.fss.livebid.serveur.support.HorlogeManuelle;

/**
 * Le publicateur JMS avec un <b>vrai broker ActiveMQ</b>, démarré dans le test
 * (non persistant, sur un port libre). Les messages passent réellement par le réseau.
 */
class PublicateurJmsTest {

    private static final long ATTENTE_MS = 10_000;

    private BrokerService broker;
    private PublicateurJms publicateur;
    private final List<Connection> connexions = new ArrayList<>();

    @AfterEach
    void arreter() throws Exception {
        if (publicateur != null) {
            publicateur.close();
        }
        for (Connection c : connexions) {
            c.close();
        }
        if (broker != null) {
            broker.stop();
            broker.waitUntilStopped();
        }
    }

    private static int portLibre() throws IOException {
        try (ServerSocket socket = new ServerSocket(0)) {
            return socket.getLocalPort();
        }
    }

    private void demarrerBroker(int port) throws Exception {
        broker = new BrokerService();
        broker.setBrokerName("test-" + port);
        broker.setPersistent(false);
        broker.setUseJmx(false);
        broker.addConnector("tcp://localhost:" + port);
        broker.start();
        broker.waitUntilStarted();
    }

    private static DemandeNouvelleEnchere demande(String depart, String pas, String reserve, long secondes) {
        return new DemandeNouvelleEnchere("Vélo de route", "", new BigDecimal(depart), new BigDecimal(pas),
                reserve == null ? null : new BigDecimal(reserve), secondes);
    }

    private static String url(int port) {
        return "failover:(tcp://localhost:" + port + ")?startupMaxReconnectAttempts=2&initialReconnectDelay=100";
    }

    /** Un client JMS « nu » pour observer ce qui sort du serveur. */
    private Session sessionObservateur(int port) throws Exception {
        LocalisateurJndi jndi = new LocalisateurJndi(url(port));
        Connection c = jndi.fabriqueConnexions().createConnection();
        connexions.add(c);
        c.start();
        return c.createSession(false, Session.AUTO_ACKNOWLEDGE);
    }

    private static EvenementEnchere evenement(MessageConsumer consommateur) throws Exception {
        MapMessage m = (MapMessage) consommateur.receive(ATTENTE_MS);
        assertNotNull(m, "aucun événement reçu");
        return CodecMessages.decoderEvenement(m);
    }

    private static NotificationUtilisateur notification(MessageConsumer consommateur) throws Exception {
        MapMessage m = (MapMessage) consommateur.receive(ATTENTE_MS);
        assertNotNull(m, "aucune notification reçue");
        return CodecMessages.decoderNotification(m);
    }

    @Test
    @DisplayName("Topic : DEUX abonnés reçoivent chacun l'offre ; la Queue de bob reçoit SURENCHERI, pas celle de carol")
    void topicEtQueues() throws Exception {
        int port = portLibre();
        demarrerBroker(port);
        Session observateur = sessionObservateur(port);
        LocalisateurJndi jndi = new LocalisateurJndi(url(port));
        MessageConsumer abonne1 = observateur.createConsumer(jndi.topicEvenements());
        MessageConsumer abonne2 = sessionObservateur(port).createConsumer(jndi.topicEvenements());
        MessageConsumer queueBob = observateur.createConsumer(jndi.queueUtilisateur("bob"));
        MessageConsumer queueCarol = observateur.createConsumer(jndi.queueUtilisateur("carol"));

        publicateur = new PublicateurJms(new LocalisateurJndi(url(port)), new HorlogeManuelle(1_000_000),
                Duration.ofMillis(200));
        GestionnaireEncheres gestionnaire = new GestionnaireEncheres(new HorlogeManuelle(1_000_000),
                ParametresEncheres.parDefaut(), publicateur);
        long id = gestionnaire.creerEnchere("alice", demande("100", "5", null, 60)).id();
        gestionnaire.placerOffre("bob", id, new BigDecimal("100"));
        gestionnaire.placerOffre("carol", id, new BigDecimal("105"));

        for (MessageConsumer abonne : List.of(abonne1, abonne2)) {
            assertEquals(TypeEvenement.ENCHERE_CREEE, evenement(abonne).type());
            EvenementEnchere premiere = evenement(abonne);
            assertEquals(TypeEvenement.OFFRE_PLACEE, premiere.type());
            assertEquals("bob", premiere.derniereOffre().encherisseur());
            EvenementEnchere seconde = evenement(abonne);
            assertEquals("carol", seconde.enchere().meneur());
            assertEquals(0, new BigDecimal("110").compareTo(seconde.enchere().minimumProchaineOffre()));
        }
        NotificationUtilisateur n = notification(queueBob);
        assertEquals(TypeNotification.SURENCHERI, n.type());
        assertEquals("carol", n.autreUtilisateur());
        assertNull(queueCarol.receive(500), "carol mène : elle ne doit rien recevoir");
    }

    @Test
    @DisplayName("Clôture : ENCHERE_CLOTUREE sur le Topic, GAGNEE au gagnant, VENDUE au vendeur")
    void cloture() throws Exception {
        int port = portLibre();
        demarrerBroker(port);
        Session observateur = sessionObservateur(port);
        LocalisateurJndi jndi = new LocalisateurJndi(url(port));
        MessageConsumer topic = observateur.createConsumer(jndi.topicEvenements());
        MessageConsumer queueAlice = observateur.createConsumer(jndi.queueUtilisateur("alice"));
        MessageConsumer queueBob = observateur.createConsumer(jndi.queueUtilisateur("bob"));

        HorlogeManuelle horloge = new HorlogeManuelle(1_000_000);
        publicateur = new PublicateurJms(new LocalisateurJndi(url(port)), horloge, Duration.ofMillis(200));
        GestionnaireEncheres gestionnaire = new GestionnaireEncheres(horloge, ParametresEncheres.parDefaut(), publicateur);
        long id = gestionnaire.creerEnchere("alice", demande("100", "5", null, 60)).id();
        gestionnaire.placerOffre("bob", id, new BigDecimal("120"));
        horloge.avancerSecondes(60);
        gestionnaire.cloturerEncheresExpirees();

        evenement(topic); // création
        evenement(topic); // offre
        EvenementEnchere fin = evenement(topic);
        assertEquals(TypeEvenement.ENCHERE_CLOTUREE, fin.type());
        assertTrue(fin.vendue());
        assertEquals("bob", fin.gagnant());
        assertEquals(TypeNotification.ENCHERE_GAGNEE, notification(queueBob).type());
        NotificationUtilisateur vendeur = notification(queueAlice);
        assertEquals(TypeNotification.ENCHERE_VENDUE, vendeur.type());
        assertEquals(0, new BigDecimal("120").compareTo(vendeur.montant()));
    }

    @Test
    @DisplayName("Ordre : 30 offres successives arrivent dans l'ordre exact (versions croissantes)")
    void ordreConserve() throws Exception {
        int port = portLibre();
        demarrerBroker(port);
        MessageConsumer topic = sessionObservateur(port).createConsumer(new LocalisateurJndi(url(port)).topicEvenements());

        publicateur = new PublicateurJms(new LocalisateurJndi(url(port)), new HorlogeManuelle(1_000_000),
                Duration.ofMillis(200));
        GestionnaireEncheres gestionnaire = new GestionnaireEncheres(new HorlogeManuelle(1_000_000),
                ParametresEncheres.parDefaut(), publicateur);
        long id = gestionnaire.creerEnchere("alice", demande("100", "5", null, 600)).id();
        for (int i = 0; i < 30; i++) {
            gestionnaire.placerOffre("encherisseur" + (i % 2), id, BigDecimal.valueOf(100 + 5L * i));
        }
        long precedente = evenement(topic).enchere().version(); // création = version 1
        for (int i = 0; i < 30; i++) {
            long version = evenement(topic).enchere().version();
            assertEquals(precedente + 1, version);
            precedente = version;
        }
    }

    @Test
    @DisplayName("Hors ligne : une notification envoyée sans consommateur est livrée plus tard")
    void notificationHorsLigne() throws Exception {
        int port = portLibre();
        demarrerBroker(port);
        publicateur = new PublicateurJms(new LocalisateurJndi(url(port)), new HorlogeManuelle(1_000_000),
                Duration.ofMillis(200));
        GestionnaireEncheres gestionnaire = new GestionnaireEncheres(new HorlogeManuelle(1_000_000),
                ParametresEncheres.parDefaut(), publicateur);
        long id = gestionnaire.creerEnchere("alice", demande("100", "5", null, 60)).id();
        gestionnaire.placerOffre("bob", id, new BigDecimal("100"));
        gestionnaire.placerOffre("carol", id, new BigDecimal("105")); // bob, déconnecté, est surenchéri
        Thread.sleep(500);

        // bob « se reconnecte » seulement maintenant
        MessageConsumer queueBob = sessionObservateur(port)
                .createConsumer(new LocalisateurJndi(url(port)).queueUtilisateur("bob"));
        assertEquals(TypeNotification.SURENCHERI, notification(queueBob).type());
    }

    @Test
    @DisplayName("Broker absent au démarrage : les messages attendent, puis partent quand il arrive")
    void brokerAbsentAuDemarrage() throws Exception {
        int port = portLibre();
        publicateur = new PublicateurJms(new LocalisateurJndi(url(port)), new HorlogeManuelle(1_000_000),
                Duration.ofMillis(300));
        GestionnaireEncheres gestionnaire = new GestionnaireEncheres(new HorlogeManuelle(1_000_000),
                ParametresEncheres.parDefaut(), publicateur);
        long id = gestionnaire.creerEnchere("alice", demande("100", "5", null, 60)).id();
        // Les offres restent acceptées : RMI et l'état ne dépendent pas du broker
        gestionnaire.placerOffre("bob", id, new BigDecimal("100"));
        gestionnaire.placerOffre("carol", id, new BigDecimal("105"));

        Thread.sleep(1_000);
        demarrerBroker(port); // le broker arrive enfin
        MessageConsumer queueBob = sessionObservateur(port)
                .createConsumer(new LocalisateurJndi(url(port)).queueUtilisateur("bob"));
        assertEquals(TypeNotification.SURENCHERI, notification(queueBob).type());
    }
}

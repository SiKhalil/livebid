package tn.fss.livebid.client.messagerie;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.math.BigDecimal;
import java.net.ServerSocket;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import jakarta.jms.Connection;
import jakarta.jms.JMSException;
import jakarta.jms.MessageProducer;
import jakarta.jms.Session;

import org.apache.activemq.broker.BrokerService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import tn.fss.livebid.commun.dto.ResumeEnchere;
import tn.fss.livebid.commun.evenement.EvenementEnchere;
import tn.fss.livebid.commun.evenement.NotificationUtilisateur;
import tn.fss.livebid.commun.evenement.TypeEvenement;
import tn.fss.livebid.commun.evenement.TypeNotification;
import tn.fss.livebid.commun.messagerie.CodecMessages;
import tn.fss.livebid.commun.messagerie.LocalisateurJndi;

/** L'abonné JMS du client, face à un vrai broker ActiveMQ démarré dans le test. */
class AbonneEvenementsTest {

    private BrokerService broker;
    private String url;
    private Connection connexionProducteur;
    private Session session;
    private MessageProducer producteur;
    private AbonneEvenements abonne;

    /** Écouteur de test : range ce qu'il reçoit et prévient quand le compte est bon. */
    private static final class Collecteur implements AbonneEvenements.Ecouteur {
        final List<EvenementEnchere> evenements = new CopyOnWriteArrayList<>();
        final List<NotificationUtilisateur> notifications = new CopyOnWriteArrayList<>();
        final CountDownLatch attendus;

        Collecteur(int nombreAttendu) {
            attendus = new CountDownLatch(nombreAttendu);
        }

        @Override
        public void evenementRecu(EvenementEnchere e) {
            evenements.add(e);
            attendus.countDown();
        }

        @Override
        public void notificationRecue(NotificationUtilisateur n) {
            notifications.add(n);
            attendus.countDown();
        }
    }

    @BeforeEach
    void demarrerBroker() throws Exception {
        int port;
        try (ServerSocket socket = new ServerSocket(0)) {
            port = socket.getLocalPort();
        }
        broker = new BrokerService();
        broker.setBrokerName("test-client-" + port);
        broker.setPersistent(false);
        broker.setUseJmx(false);
        broker.addConnector("tcp://localhost:" + port);
        broker.start();
        broker.waitUntilStarted();
        url = "failover:(tcp://localhost:" + port + ")?startupMaxReconnectAttempts=2&initialReconnectDelay=100";

        connexionProducteur = new LocalisateurJndi(url).fabriqueConnexions().createConnection();
        session = connexionProducteur.createSession(false, Session.AUTO_ACKNOWLEDGE);
        producteur = session.createProducer(null);
    }

    @AfterEach
    void arreter() throws Exception {
        if (abonne != null) {
            abonne.close();
        }
        connexionProducteur.close();
        broker.stop();
        broker.waitUntilStopped();
    }

    private static EvenementEnchere offre(long version) {
        ResumeEnchere r = new ResumeEnchere(1, "Vélo", "alice", new BigDecimal("100"), new BigDecimal("105"),
                new BigDecimal("110"), "carol", 2, 999L, true, false, true, 0, version);
        return new EvenementEnchere(TypeEvenement.OFFRE_PLACEE, r, null, false, null, false, 1L);
    }

    private static NotificationUtilisateur surencheri(String destinataire) {
        return surencheri(destinataire, "instance-actuelle");
    }

    private static NotificationUtilisateur surencheri(String destinataire, String instance) {
        return new NotificationUtilisateur(TypeNotification.SURENCHERI, destinataire, 1, "Vélo",
                new BigDecimal("105"), "carol", 1L, instance);
    }

    @Test
    @DisplayName("Notifications d'un démarrage PRÉCÉDENT du serveur : retirées de la Queue mais ignorées")
    void notificationsAnciennesIgnorees() throws Exception {
        LocalisateurJndi jndi = new LocalisateurJndi(url);
        // Restes d'un ancien démarrage, puis une notification du démarrage actuel
        producteur.send(jndi.queueUtilisateur("bob"), CodecMessages.encoder(session, surencheri("bob", "ancienne")));
        producteur.send(jndi.queueUtilisateur("bob"), CodecMessages.encoder(session, surencheri("bob", "ancienne")));
        producteur.send(jndi.queueUtilisateur("bob"), CodecMessages.encoder(session, surencheri("bob", "instance-actuelle")));

        Collecteur collecteur = new Collecteur(1);
        abonne = new AbonneEvenements(new LocalisateurJndi(url), "bob", collecteur, "instance-actuelle");
        abonne.demarrer();
        assertTrue(collecteur.attendus.await(10, TimeUnit.SECONDS), "notification actuelle non reçue");
        Thread.sleep(300);
        assertEquals(1, collecteur.notifications.size());
        assertEquals("instance-actuelle", collecteur.notifications.getFirst().instanceServeur());
    }

    @Test
    @DisplayName("Reçoit les événements du Topic et SEULEMENT les notifications de sa propre Queue")
    void recoitTopicEtSaQueue() throws Exception {
        Collecteur collecteur = new Collecteur(2);
        LocalisateurJndi jndi = new LocalisateurJndi(url);
        abonne = new AbonneEvenements(new LocalisateurJndi(url), "bob", collecteur);
        abonne.demarrer();

        producteur.send(jndi.topicEvenements(), CodecMessages.encoder(session, offre(3)));
        producteur.send(jndi.queueUtilisateur("carol"), CodecMessages.encoder(session, surencheri("carol")));
        producteur.send(jndi.queueUtilisateur("bob"), CodecMessages.encoder(session, surencheri("bob")));

        assertTrue(collecteur.attendus.await(10, TimeUnit.SECONDS), "messages non reçus");
        Thread.sleep(300); // laisse le temps à un éventuel message en trop d'arriver
        assertEquals(1, collecteur.evenements.size());
        assertEquals(3, collecteur.evenements.getFirst().enchere().version());
        assertEquals(1, collecteur.notifications.size());
        assertEquals("bob", collecteur.notifications.getFirst().destinataire());
    }

    @Test
    @DisplayName("Notification envoyée AVANT la connexion : livrée dès l'abonnement (Queue)")
    void notificationEnAttente() throws Exception {
        LocalisateurJndi jndi = new LocalisateurJndi(url);
        producteur.send(jndi.queueUtilisateur("bob"), CodecMessages.encoder(session, surencheri("bob")));

        Collecteur collecteur = new Collecteur(1);
        abonne = new AbonneEvenements(new LocalisateurJndi(url), "bob", collecteur);
        abonne.demarrer();
        assertTrue(collecteur.attendus.await(10, TimeUnit.SECONDS), "notification en attente non livrée");
    }

    @Test
    @DisplayName("Broker injoignable : démarrer() échoue vite au lieu de bloquer indéfiniment")
    void brokerInjoignable() throws Exception {
        int portSansBroker;
        try (ServerSocket socket = new ServerSocket(0)) {
            portSansBroker = socket.getLocalPort(); // port libre : personne n'y écoute
        }
        String urlSansBroker = "failover:(tcp://localhost:" + portSansBroker
                + ")?startupMaxReconnectAttempts=2&initialReconnectDelay=100";
        abonne = new AbonneEvenements(new LocalisateurJndi(urlSansBroker), "bob", new Collecteur(1));
        long debut = System.currentTimeMillis();
        assertThrows(JMSException.class, abonne::demarrer);
        assertTrue(System.currentTimeMillis() - debut < 15_000, "trop long");
    }
}

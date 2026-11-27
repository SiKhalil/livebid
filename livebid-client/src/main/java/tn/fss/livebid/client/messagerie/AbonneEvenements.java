package tn.fss.livebid.client.messagerie;

import java.util.Objects;
import java.util.logging.Level;
import java.util.logging.Logger;

import javax.naming.NamingException;

import jakarta.jms.Connection;
import jakarta.jms.JMSException;
import jakarta.jms.MapMessage;
import jakarta.jms.Message;
import jakarta.jms.Session;

import org.apache.activemq.ActiveMQConnection;
import org.apache.activemq.transport.DefaultTransportListener;

import tn.fss.livebid.commun.evenement.EvenementEnchere;
import tn.fss.livebid.commun.evenement.NotificationUtilisateur;
import tn.fss.livebid.commun.messagerie.CodecMessages;
import tn.fss.livebid.commun.messagerie.LocalisateurJndi;

/**
 * <b>Consommateur JMS</b> du client : reçoit, sans les demander, les messages poussés par le
 * serveur via le broker.
 *
 * <ul>
 *   <li><b>Abonné au Topic</b> public : chaque client reçoit sa propre copie de chaque événement
 *       (publish/subscribe). Abonnement non durable : pendant une déconnexion, les événements
 *       publics sont manqués — sans gravité, car le client recharge l'état par RMI au retour.</li>
 *   <li><b>Consommateur de SA Queue</b> privée {@code livebid.utilisateur.<pseudo>} (point à
 *       point) : les notifications envoyées pendant son absence l'attendent dans le broker et
 *       arrivent dès qu'il se connecte.</li>
 * </ul>
 *
 * <p><b>Threads</b> : JMS appelle les {@code MessageListener} sur un thread à lui (un par
 * session ; nos deux consommateurs partagent la même session, donc leurs messages sont traités
 * l'un après l'autre). L'{@link Ecouteur} est donc appelé hors du thread JavaFX : l'IHM devra
 * repasser sur ce thread avec {@code Platform.runLater} (phase 4).</p>
 */
public final class AbonneEvenements implements AutoCloseable {

    private static final Logger JOURNAL = Logger.getLogger(AbonneEvenements.class.getName());

    /** Ce que le client fait des messages reçus. Appelé sur le thread de livraison JMS. */
    public interface Ecouteur {
        void evenementRecu(EvenementEnchere evenement);

        void notificationRecue(NotificationUtilisateur notification);

        /** Connexion au broker perdue ({@code false}) puis rétablie ({@code true}). */
        default void connexionBroker(boolean connecte) {
        }
    }

    private final LocalisateurJndi jndi;
    private final String pseudo;
    private final Ecouteur ecouteur;
    private final String instanceServeur;
    private Connection connexion;

    /** Sans filtrage des notifications par instance du serveur. */
    public AbonneEvenements(LocalisateurJndi jndi, String pseudo, Ecouteur ecouteur) {
        this(jndi, pseudo, ecouteur, null);
    }

    /**
     * @param instanceServeur démarrage du serveur auquel on est connecté
     *                        ({@code InfosSession.instanceServeur()}). Les notifications restées
     *                        dans la Queue depuis un démarrage PRÉCÉDENT concernent des enchères
     *                        qui n'existent plus : elles sont consommées (donc retirées) mais
     *                        ignorées. {@code null} = pas de filtrage.
     */
    public AbonneEvenements(LocalisateurJndi jndi, String pseudo, Ecouteur ecouteur, String instanceServeur) {
        this.jndi = Objects.requireNonNull(jndi, "jndi");
        this.pseudo = Objects.requireNonNull(pseudo, "pseudo");
        this.ecouteur = Objects.requireNonNull(ecouteur, "ecouteur");
        this.instanceServeur = instanceServeur;
    }

    /**
     * Se connecte au broker et s'abonne. Appel <b>bloquant</b> (quelques secondes au plus si le
     * broker est absent) : à faire hors du thread JavaFX.
     *
     * @throws JMSException    broker injoignable
     * @throws NamingException configuration JNDI invalide
     */
    public void demarrer() throws JMSException, NamingException {
        connexion = jndi.fabriqueConnexions().createConnection();
        if (connexion instanceof ActiveMQConnection activeMq) {
            // Spécifique à ActiveMQ : être prévenu des coupures gérées par le transport failover
            activeMq.addTransportListener(new DefaultTransportListener() {
                /** ActiveMQ signale aussi la PREMIÈRE connexion comme « rétablie » : on l'ignore. */
                private volatile boolean interrompue;

                @Override
                public void transportInterupted() {
                    interrompue = true;
                    ecouteur.connexionBroker(false);
                }

                @Override
                public void transportResumed() {
                    if (interrompue) {
                        interrompue = false;
                        ecouteur.connexionBroker(true);
                    }
                }
            });
        }
        try {
            Session session = connexion.createSession(false, Session.AUTO_ACKNOWLEDGE);
            session.createConsumer(jndi.topicEvenements()).setMessageListener(this::surEvenement);
            session.createConsumer(jndi.queueUtilisateur(pseudo)).setMessageListener(this::surNotification);
            connexion.start(); // la livraison des messages commence ici
        } catch (JMSException | NamingException | RuntimeException e) {
            close();
            throw e;
        }
    }

    private void surEvenement(Message message) {
        // Une exception qui sortirait d'onMessage provoquerait une nouvelle livraison du
        // même message : on l'intercepte et on la journalise.
        try {
            if (message instanceof MapMessage map) {
                ecouteur.evenementRecu(CodecMessages.decoderEvenement(map));
            }
        } catch (JMSException | RuntimeException e) {
            JOURNAL.log(Level.WARNING, "Événement illisible ignoré", e);
        }
    }

    private void surNotification(Message message) {
        try {
            if (message instanceof MapMessage map) {
                NotificationUtilisateur notification = CodecMessages.decoderNotification(map);
                if (instanceServeur != null && !instanceServeur.equals(notification.instanceServeur())) {
                    JOURNAL.fine(() -> "Notification d'un démarrage précédent du serveur ignorée : " + notification);
                    return;
                }
                ecouteur.notificationRecue(notification);
            }
        } catch (JMSException | RuntimeException e) {
            JOURNAL.log(Level.WARNING, "Notification illisible ignorée", e);
        }
    }

    @Override
    public void close() {
        if (connexion != null) {
            try {
                connexion.close(); // ferme aussi la session et les consommateurs
            } catch (JMSException e) {
                JOURNAL.fine(() -> "Fermeture JMS : " + e.getMessage());
            }
            connexion = null;
        }
        try {
            jndi.close();
        } catch (NamingException e) {
            JOURNAL.fine(() -> "Fermeture JNDI : " + e.getMessage());
        }
    }
}

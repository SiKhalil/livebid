package tn.fss.livebid.commun.messagerie;

import java.util.Hashtable;

import javax.naming.Context;
import javax.naming.InitialContext;
import javax.naming.NamingException;

import jakarta.jms.ConnectionFactory;
import jakarta.jms.Queue;
import jakarta.jms.Topic;

/**
 * <b>JNDI</b> : retrouve les ressources JMS (« objets administrés ») par leur <b>nom logique</b>.
 *
 * <p>{@code new InitialContext()} lit {@code jndi.properties} : quel fournisseur JNDI utiliser
 * (celui d'ActiveMQ), l'adresse du broker, et la correspondance « nom logique → ressource ».
 * Le reste du code ne contient donc ni adresse de broker, ni nom de classe ActiveMQ : changer
 * de broker se fait dans la configuration, sans recompiler.</p>
 *
 * <p>Remarque d'entretien : on utilise {@code jakarta.jms} (Jakarta Messaging, implémenté par
 * ActiveMQ 6) mais {@code javax.naming} — JNDI fait partie de Java SE et n'a pas changé de nom.</p>
 *
 * <p>Un {@link InitialContext} n'est pas thread-safe : chaque instance doit être utilisée par
 * un seul thread à la fois.</p>
 */
public final class LocalisateurJndi implements AutoCloseable {

    private final Context contexte;

    /** Utilise l'adresse du broker indiquée dans {@code jndi.properties}. */
    public LocalisateurJndi() throws NamingException {
        this(null);
    }

    /**
     * @param urlBroker adresse du broker (ex. {@link Destinations#urlBroker(String)}), ou
     *                  {@code null} pour garder celle de {@code jndi.properties}
     */
    public LocalisateurJndi(String urlBroker) throws NamingException {
        Hashtable<String, Object> environnement = new Hashtable<>();
        if (urlBroker != null) {
            // Les valeurs passées ici sont prioritaires sur celles de jndi.properties
            environnement.put(Context.PROVIDER_URL, urlBroker);
        }
        this.contexte = new InitialContext(environnement);
    }

    /** La fabrique de connexions JMS. */
    public ConnectionFactory fabriqueConnexions() throws NamingException {
        return (ConnectionFactory) contexte.lookup(Destinations.JNDI_FABRIQUE);
    }

    /** Le Topic public des événements d'enchères. */
    public Topic topicEvenements() throws NamingException {
        return (Topic) contexte.lookup(Destinations.JNDI_TOPIC_EVENEMENTS);
    }

    /** La Queue privée d'un utilisateur (créée à la demande par le broker). */
    public Queue queueUtilisateur(String pseudo) throws NamingException {
        return (Queue) contexte.lookup(Destinations.PREFIXE_JNDI_QUEUE_DYNAMIQUE
                + Destinations.queueUtilisateur(pseudo));
    }

    @Override
    public void close() throws NamingException {
        contexte.close();
    }
}

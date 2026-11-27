package tn.fss.livebid.commun.messagerie;

/**
 * Tous les noms JMS/JNDI de LiveBid, en un seul endroit (le serveur et les clients doivent
 * utiliser exactement les mêmes).
 */
public final class Destinations {

    /** Nom JNDI de la fabrique de connexions (déclaré dans {@code jndi.properties}). */
    public static final String JNDI_FABRIQUE = "FabriqueConnexionsLiveBid";

    /** Nom JNDI du Topic public (déclaré dans {@code jndi.properties}). */
    public static final String JNDI_TOPIC_EVENEMENTS = "EvenementsEncheres";

    /** Préfixe des Queues privées : {@code livebid.utilisateur.<pseudo>}. */
    public static final String PREFIXE_QUEUE_UTILISATEUR = "livebid.utilisateur.";

    /** Préfixe JNDI d'ActiveMQ pour obtenir une Queue créée à la demande. */
    public static final String PREFIXE_JNDI_QUEUE_DYNAMIQUE = "dynamicQueues/";

    /** Propriété JMS (en-tête) : type d'événement ou de notification. */
    public static final String PROP_TYPE = "type";

    /** Propriété JMS (en-tête) : identifiant de l'enchère concernée. */
    public static final String PROP_ID_ENCHERE = "idEnchere";

    /** Port par défaut du broker ActiveMQ (protocole OpenWire). */
    public static final int PORT_BROKER_DEFAUT = 61616;

    private Destinations() {
    }

    /** Nom de la Queue privée d'un utilisateur. */
    public static String queueUtilisateur(String pseudo) {
        return PREFIXE_QUEUE_UTILISATEUR + pseudo;
    }

    /**
     * Adresse du broker qui tourne sur une autre machine, avec les mêmes options que
     * {@code jndi.properties} (reconnexion automatique, abandon rapide au démarrage).
     */
    public static String urlBroker(String hote) {
        return "failover:(tcp://" + hote + ":" + PORT_BROKER_DEFAUT
                + ")?startupMaxReconnectAttempts=2&initialReconnectDelay=500";
    }
}

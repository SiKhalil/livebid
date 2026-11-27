package tn.fss.livebid.commun.messagerie;

import java.math.BigDecimal;

import jakarta.jms.JMSException;
import jakarta.jms.MapMessage;
import jakarta.jms.Session;

import tn.fss.livebid.commun.dto.ResumeEnchere;
import tn.fss.livebid.commun.dto.VueOffre;
import tn.fss.livebid.commun.evenement.EvenementEnchere;
import tn.fss.livebid.commun.evenement.NotificationUtilisateur;
import tn.fss.livebid.commun.evenement.TypeEvenement;
import tn.fss.livebid.commun.evenement.TypeNotification;

/**
 * Conversion entre nos événements Java et des messages JMS de type {@link MapMessage}.
 *
 * <h2>Pourquoi MapMessage ?</h2>
 * <ul>
 *   <li>{@code ObjectMessage} (objet Java sérialisé) : ActiveMQ refuse par défaut de
 *       désérialiser des classes qui ne sont pas explicitement déclarées « de confiance »
 *       (risque de sécurité), et chaque client devrait avoir nos classes Java.</li>
 *   <li>{@code TextMessage} en JSON : il faudrait une bibliothèque JSON de plus.</li>
 *   <li>{@code MapMessage} : des paires clé/valeur typées, lisibles par n'importe quel client
 *       JMS, sans dépendance supplémentaire.</li>
 * </ul>
 * <p>Les montants sont transmis en texte ({@code "105.500"}) pour ne rien perdre de leur
 * précision (jamais de {@code double} pour de l'argent).</p>
 *
 * <p>Le type et l'identifiant d'enchère sont aussi mis en <b>propriétés</b> (en-têtes) du
 * message : un client pourrait filtrer avec un sélecteur JMS, par ex. {@code "idEnchere = 3"}.</p>
 */
public final class CodecMessages {

    private CodecMessages() {
    }

    // ------------------------------------------------------------------ événements (Topic)

    public static MapMessage encoder(Session session, EvenementEnchere e) throws JMSException {
        MapMessage message = session.createMapMessage();
        remplir(message, e);
        return message;
    }

    /** Écrit l'événement dans un message vide (séparé d'{@link #encoder} pour les tests). */
    public static void remplir(MapMessage m, EvenementEnchere e) throws JMSException {
        ResumeEnchere r = e.enchere();
        m.setStringProperty(Destinations.PROP_TYPE, e.type().name());
        m.setLongProperty(Destinations.PROP_ID_ENCHERE, r.id());

        m.setLong("id", r.id());
        m.setString("titre", r.titre());
        m.setString("vendeur", r.vendeur());
        m.setString("prixDepart", texte(r.prixDepart()));
        m.setString("prixActuel", texte(r.prixActuel()));
        m.setString("minimumProchaineOffre", texte(r.minimumProchaineOffre()));
        m.setString("meneur", r.meneur());
        m.setInt("nombreOffres", r.nombreOffres());
        m.setLong("fin", r.fin());
        m.setBoolean("ouverte", r.ouverte());
        m.setBoolean("avecReserve", r.avecReserve());
        m.setBoolean("reserveAtteinte", r.reserveAtteinte());
        m.setInt("nombreProlongations", r.nombreProlongations());
        m.setLong("version", r.version());

        if (e.derniereOffre() != null) {
            m.setString("offre.encherisseur", e.derniereOffre().encherisseur());
            m.setString("offre.montant", texte(e.derniereOffre().montant()));
            m.setLong("offre.horodatage", e.derniereOffre().horodatage());
            m.setBoolean("offre.automatique", e.derniereOffre().automatique());
        }
        m.setBoolean("prolongee", e.prolongee());
        m.setString("gagnant", e.gagnant());
        m.setBoolean("vendue", e.vendue());
        m.setLong("heureServeur", e.heureServeur());
    }

    public static EvenementEnchere decoderEvenement(MapMessage m) throws JMSException {
        ResumeEnchere r = new ResumeEnchere(
                m.getLong("id"),
                m.getString("titre"),
                m.getString("vendeur"),
                montant(m.getString("prixDepart")),
                montant(m.getString("prixActuel")),
                montant(m.getString("minimumProchaineOffre")),
                m.getString("meneur"),
                m.getInt("nombreOffres"),
                m.getLong("fin"),
                m.getBoolean("ouverte"),
                m.getBoolean("avecReserve"),
                m.getBoolean("reserveAtteinte"),
                m.getInt("nombreProlongations"),
                m.getLong("version"));
        VueOffre offre = m.itemExists("offre.montant")
                ? new VueOffre(m.getString("offre.encherisseur"), montant(m.getString("offre.montant")),
                        m.getLong("offre.horodatage"), m.getBoolean("offre.automatique"))
                : null;
        return new EvenementEnchere(
                TypeEvenement.valueOf(m.getStringProperty(Destinations.PROP_TYPE)),
                r, offre, m.getBoolean("prolongee"), m.getString("gagnant"), m.getBoolean("vendue"),
                m.getLong("heureServeur"));
    }

    // ------------------------------------------------------------------ notifications (Queues)

    public static MapMessage encoder(Session session, NotificationUtilisateur n) throws JMSException {
        MapMessage message = session.createMapMessage();
        remplir(message, n);
        return message;
    }

    public static void remplir(MapMessage m, NotificationUtilisateur n) throws JMSException {
        m.setStringProperty(Destinations.PROP_TYPE, n.type().name());
        m.setLongProperty(Destinations.PROP_ID_ENCHERE, n.idEnchere());
        m.setString("destinataire", n.destinataire());
        m.setLong("idEnchere", n.idEnchere());
        m.setString("titre", n.titre());
        m.setString("montant", texte(n.montant()));
        m.setString("autreUtilisateur", n.autreUtilisateur());
        m.setLong("heureServeur", n.heureServeur());
        m.setString("instanceServeur", n.instanceServeur());
    }

    public static NotificationUtilisateur decoderNotification(MapMessage m) throws JMSException {
        return new NotificationUtilisateur(
                TypeNotification.valueOf(m.getStringProperty(Destinations.PROP_TYPE)),
                m.getString("destinataire"),
                m.getLong("idEnchere"),
                m.getString("titre"),
                montant(m.getString("montant")),
                m.getString("autreUtilisateur"),
                m.getLong("heureServeur"),
                m.getString("instanceServeur"));
    }

    // ------------------------------------------------------------------ outils

    private static String texte(BigDecimal montant) {
        return montant == null ? null : montant.toPlainString();
    }

    private static BigDecimal montant(String texte) {
        return texte == null ? null : new BigDecimal(texte);
    }
}

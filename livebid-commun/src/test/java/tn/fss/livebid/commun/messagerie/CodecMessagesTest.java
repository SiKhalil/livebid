package tn.fss.livebid.commun.messagerie;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;

import org.apache.activemq.command.ActiveMQMapMessage;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import tn.fss.livebid.commun.dto.ResumeEnchere;
import tn.fss.livebid.commun.dto.VueOffre;
import tn.fss.livebid.commun.evenement.EvenementEnchere;
import tn.fss.livebid.commun.evenement.NotificationUtilisateur;
import tn.fss.livebid.commun.evenement.TypeEvenement;
import tn.fss.livebid.commun.evenement.TypeNotification;

/** Aller-retour objet → MapMessage → objet, sans broker. */
class CodecMessagesTest {

    private static ResumeEnchere resume(BigDecimal prix, String meneur) {
        return new ResumeEnchere(7, "Vélo de route", "alice", new BigDecimal("100"), prix,
                prix == null ? new BigDecimal("100") : prix.add(new BigDecimal("5")), meneur,
                prix == null ? 0 : 1, 123_456_789L, true, true, false, 1, 4);
    }

    @Test
    @DisplayName("Événement d'offre : tous les champs survivent, montants exacts compris")
    void evenementOffre() throws Exception {
        EvenementEnchere avant = new EvenementEnchere(TypeEvenement.OFFRE_PLACEE,
                resume(new BigDecimal("105.500"), "bob"),
                new VueOffre("bob", new BigDecimal("105.500"), 111L, true), true, null, false, 222L);
        ActiveMQMapMessage message = new ActiveMQMapMessage();
        CodecMessages.remplir(message, avant);

        assertEquals("OFFRE_PLACEE", message.getStringProperty(Destinations.PROP_TYPE));
        assertEquals(7L, message.getLongProperty(Destinations.PROP_ID_ENCHERE));
        assertEquals(avant, CodecMessages.decoderEvenement(message));
    }

    @Test
    @DisplayName("Événement de création : valeurs absentes (null) correctement restituées")
    void evenementSansOffre() throws Exception {
        EvenementEnchere avant = new EvenementEnchere(TypeEvenement.ENCHERE_CREEE,
                resume(null, null), null, false, null, false, 1L);
        ActiveMQMapMessage message = new ActiveMQMapMessage();
        CodecMessages.remplir(message, avant);
        assertEquals(avant, CodecMessages.decoderEvenement(message));
    }

    @Test
    @DisplayName("Notification : aller-retour et message lisible")
    void notification() throws Exception {
        NotificationUtilisateur avant = new NotificationUtilisateur(TypeNotification.SURENCHERI, "bob", 7,
                "Vélo de route", new BigDecimal("110"), "carol", 333L, "instance-1");
        ActiveMQMapMessage message = new ActiveMQMapMessage();
        CodecMessages.remplir(message, avant);
        NotificationUtilisateur apres = CodecMessages.decoderNotification(message);
        assertEquals(avant, apres);
        assertTrue(apres.message().contains("surenchéri"), apres.message());
        assertTrue(apres.message().contains("110 TND par carol"), apres.message());
    }
}

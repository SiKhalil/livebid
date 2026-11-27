package tn.fss.livebid.serveur.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.time.Duration;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import tn.fss.livebid.commun.exception.SessionInvalideException;
import tn.fss.livebid.serveur.config.ParametresEncheres;
import tn.fss.livebid.serveur.domaine.ResultatCloture;
import tn.fss.livebid.serveur.support.HorlogeManuelle;
import tn.fss.livebid.serveur.support.PublicateurEnregistreur;

/** La minuterie clôt seule les enchères expirées et fait expirer seule les sessions inactives. */
class MinuterieServeurTest {

    @Test
    @DisplayName("Sans aucun appel extérieur, l'enchère expirée est close et le gagnant désigné")
    void clotureAutomatique() throws Exception {
        HorlogeManuelle horloge = new HorlogeManuelle(1_000_000);
        PublicateurEnregistreur publicateur = new PublicateurEnregistreur();
        GestionnaireEncheres encheres = new GestionnaireEncheres(horloge, ParametresEncheres.parDefaut(), publicateur);
        GestionnaireSessions sessions = new GestionnaireSessions(horloge, Duration.ofSeconds(30));
        long id = encheres.creerEnchere("alice", ReglesEnchereTest.demande("100", "5", null, 60)).id();
        encheres.placerOffre("bob", id, new BigDecimal("100"));
        String jeton = sessions.ouvrirSession("carol");

        try (MinuterieServeur minuterie = new MinuterieServeur(encheres, sessions,
                Duration.ofMillis(20), Duration.ofMillis(20))) {
            minuterie.demarrer();
            horloge.avancerSecondes(61); // l'échéance et le délai de session sont dépassés

            long limite = System.currentTimeMillis() + 5_000;
            while (publicateur.clotures().isEmpty() && System.currentTimeMillis() < limite) {
                Thread.sleep(10);
            }
        }

        assertEquals(1, publicateur.clotures().size(), "la minuterie aurait dû clore l'enchère");
        ResultatCloture r = publicateur.clotures().getFirst();
        assertTrue(r.vendue());
        assertEquals("bob", r.gagnant());
        assertThrows(SessionInvalideException.class, () -> sessions.verifier(jeton));
    }
}

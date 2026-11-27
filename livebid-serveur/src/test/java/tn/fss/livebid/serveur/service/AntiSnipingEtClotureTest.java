package tn.fss.livebid.serveur.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import tn.fss.livebid.commun.exception.OffreRefuseeException;
import tn.fss.livebid.commun.exception.RaisonRefus;
import tn.fss.livebid.serveur.config.ParametresEncheres;
import tn.fss.livebid.serveur.domaine.ResultatCloture;
import tn.fss.livebid.serveur.domaine.ResultatOffre;
import tn.fss.livebid.serveur.domaine.StatutEnchere;
import tn.fss.livebid.serveur.support.HorlogeManuelle;
import tn.fss.livebid.serveur.support.PublicateurEnregistreur;

/** Anti-sniping, clôture et désignation du gagnant — testés instantanément grâce à l'horloge manuelle. */
class AntiSnipingEtClotureTest {

    private static final long DEPART = 1_000_000;
    private HorlogeManuelle horloge;
    private PublicateurEnregistreur publicateur;
    private GestionnaireEncheres gestionnaire;

    @BeforeEach
    void preparer() {
        horloge = new HorlogeManuelle(DEPART);
        publicateur = new PublicateurEnregistreur();
        gestionnaire = new GestionnaireEncheres(horloge, ParametresEncheres.parDefaut(), publicateur);
    }

    private long ouvrir(String reserve) throws Exception {
        return gestionnaire.creerEnchere("alice", ReglesEnchereTest.demande("100", "5", reserve, 60)).id();
    }

    @Test
    @DisplayName("Offre avec 30 s restantes : pas de prolongation")
    void pasDeProlongation() throws Exception {
        long id = ouvrir(null);
        horloge.avancerSecondes(30);
        ResultatOffre r = gestionnaire.placerOffre("bob", id, new BigDecimal("100"));
        assertFalse(r.prolongee());
        assertEquals(DEPART + 60_000, r.apres().fin());
    }

    @Test
    @DisplayName("Offre avec 4 s restantes : la fin devient maintenant + 10 s")
    void offreTardiveProlonge() throws Exception {
        long id = ouvrir(null);
        horloge.avancerSecondes(56); // il reste 4 s
        ResultatOffre r = gestionnaire.placerOffre("bob", id, new BigDecimal("100"));
        assertTrue(r.prolongee());
        assertEquals(horloge.millis() + 10_000, r.apres().fin());
        assertEquals(1, r.apres().nombreProlongations());

        // Deuxième offre tardive : nouvelle prolongation
        horloge.avancerSecondes(9);
        ResultatOffre encore = gestionnaire.placerOffre("carol", id, new BigDecimal("105"));
        assertTrue(encore.prolongee());
        assertEquals(2, encore.apres().nombreProlongations());
    }

    @Test
    @DisplayName("La minuterie ne clôt pas une enchère avant son échéance")
    void pasDeClotureAvantLaFin() throws Exception {
        ouvrir(null);
        horloge.avancerSecondes(59);
        assertEquals(0, gestionnaire.cloturerEncheresExpirees());
    }

    @Test
    @DisplayName("Une prolongation repousse bien la clôture")
    void prolongationRepousseLaCloture() throws Exception {
        long id = ouvrir(null);
        horloge.avancerSecondes(58);
        gestionnaire.placerOffre("bob", id, new BigDecimal("100")); // nouvelle fin = maintenant + 10 s
        horloge.avancerSecondes(5);                                   // l'échéance d'origine est dépassée…
        assertEquals(0, gestionnaire.cloturerEncheresExpirees());     // …mais l'enchère est toujours ouverte
        horloge.avancerSecondes(5);
        assertEquals(1, gestionnaire.cloturerEncheresExpirees());
    }

    @Test
    @DisplayName("Sans offre : invendue")
    void sansOffreInvendue() throws Exception {
        long id = ouvrir(null);
        horloge.avancerSecondes(60);
        assertEquals(1, gestionnaire.cloturerEncheresExpirees());
        ResultatCloture r = publicateur.clotures().getFirst();
        assertFalse(r.vendue());
        assertNull(r.gagnant());
        assertEquals(StatutEnchere.CLOTUREE, gestionnaire.consulterEnchere(id).statut());
    }

    @Test
    @DisplayName("Avec offres : vendue au dernier meilleur enchérisseur")
    void meilleurEncherisseurGagne() throws Exception {
        long id = ouvrir(null);
        gestionnaire.placerOffre("bob", id, new BigDecimal("100"));
        gestionnaire.placerOffre("carol", id, new BigDecimal("120"));
        horloge.avancerSecondes(60);
        gestionnaire.cloturerEncheresExpirees();
        ResultatCloture r = publicateur.clotures().getFirst();
        assertTrue(r.vendue());
        assertEquals("carol", r.gagnant());
        assertEquals(0, new BigDecimal("120").compareTo(r.prixFinal()));
    }

    @Test
    @DisplayName("Prix de réserve non atteint : invendue ; atteint : vendue")
    void prixDeReserve() throws Exception {
        long nonAtteint = ouvrir("150");
        long atteint = ouvrir("150");
        gestionnaire.placerOffre("bob", nonAtteint, new BigDecimal("140"));
        gestionnaire.placerOffre("bob", atteint, new BigDecimal("150"));
        horloge.avancerSecondes(60);
        assertEquals(2, gestionnaire.cloturerEncheresExpirees());
        for (ResultatCloture r : publicateur.clotures()) {
            assertEquals(r.apres().id() == atteint, r.vendue());
        }
    }

    @Test
    @DisplayName("Une offre après l'échéance est refusée, même si la minuterie n'est pas encore passée")
    void offreApresEcheanceRefusee() throws Exception {
        long id = ouvrir(null);
        horloge.avancerSecondes(60); // échéance atteinte, cloturerEncheresExpirees() pas encore appelée
        OffreRefuseeException e = assertThrows(OffreRefuseeException.class,
                () -> gestionnaire.placerOffre("bob", id, new BigDecimal("100")));
        assertEquals(RaisonRefus.ENCHERE_TERMINEE, e.getRaison());
    }

    @Test
    @DisplayName("Une enchère n'est close qu'une seule fois")
    void clotureUnique() throws Exception {
        ouvrir(null);
        horloge.avancerSecondes(60);
        assertEquals(1, gestionnaire.cloturerEncheresExpirees());
        assertEquals(0, gestionnaire.cloturerEncheresExpirees());
        assertEquals(1, publicateur.clotures().size());
    }
}

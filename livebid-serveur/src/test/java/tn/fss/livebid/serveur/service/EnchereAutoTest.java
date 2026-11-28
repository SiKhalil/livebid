package tn.fss.livebid.serveur.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;

import tn.fss.livebid.commun.exception.OffreRefuseeException;
import tn.fss.livebid.commun.exception.RaisonRefus;
import tn.fss.livebid.serveur.config.ParametresEncheres;
import tn.fss.livebid.serveur.domaine.EtatEnchere;
import tn.fss.livebid.serveur.domaine.Offre;
import tn.fss.livebid.serveur.domaine.ResultatOffre;
import tn.fss.livebid.serveur.support.HorlogeManuelle;
import tn.fss.livebid.serveur.support.PublicateurEnregistreur;

/** Enchère automatique : règles, duels, secret du maximum et concurrence. Départ 100, pas 5. */
class EnchereAutoTest {

    private HorlogeManuelle horloge;
    private PublicateurEnregistreur publicateur;
    private GestionnaireEncheres gestionnaire;
    private long id;

    @BeforeEach
    void preparer() throws Exception {
        horloge = new HorlogeManuelle(1_000_000);
        publicateur = new PublicateurEnregistreur();
        gestionnaire = new GestionnaireEncheres(horloge, ParametresEncheres.parDefaut(), publicateur);
        id = gestionnaire.creerEnchere("vendeur", ReglesEnchereTest.demande("100", "5", null, 600)).id();
    }

    private static BigDecimal tnd(String v) {
        return new BigDecimal(v);
    }

    private static void assertMontant(String attendu, BigDecimal reel) {
        assertEquals(0, tnd(attendu).compareTo(reel), "attendu " + attendu + ", obtenu " + reel);
    }

    @Test
    @DisplayName("Seul enchérisseur automatique : le serveur enchérit aussitôt au prix de départ")
    void seulEncherisseurAutomatique() throws Exception {
        EtatEnchere apres = gestionnaire.definirEnchereAuto("bob", id, tnd("200"));
        assertEquals("bob", apres.meneur());
        assertMontant("100", apres.prixActuel());
        assertTrue(apres.offres().getLast().automatique());
    }

    @Test
    @DisplayName("Offre manuelle sous le maximum : acceptée puis AUSSITÔT dépassée par l'automatique")
    void offreManuelleDepassee() throws Exception {
        gestionnaire.definirEnchereAuto("bob", id, tnd("200"));          // bob mène à 100
        List<ResultatOffre> r = gestionnaire.placerOffreAvecReponses("carol", id, tnd("150"));

        assertEquals(2, r.size());
        assertEquals("bob", r.get(0).ancienMeneur());     // l'offre de carol surenchérit bob…
        assertEquals("bob", r.get(1).encherisseur());      // …qui répond automatiquement
        assertEquals("carol", r.get(1).ancienMeneur());    // → carol est prévenue (SURENCHERI)
        assertMontant("155", r.get(1).apres().prixActuel());
        assertEquals("bob", r.get(1).apres().meneur());
    }

    @Test
    @DisplayName("Meneur aussitôt remis en tête par son automatique : pas d'alerte « surenchéri » pour lui")
    void pasDAlerteSiLAutomatiqueReprendLaTete() throws Exception {
        gestionnaire.definirEnchereAuto("bob", id, tnd("200"));       // 1 offre annoncée : bob à 100
        gestionnaire.placerOffreAvecReponses("carol", id, tnd("150")); // carol 150, puis bob 155

        List<ResultatOffre> annoncees = publicateur.offres();
        assertEquals(3, annoncees.size());                 // toutes les offres sont bien diffusées
        assertNull(annoncees.get(1).ancienMeneur());       // bob n'est pas prévenu : il n'a pas perdu la tête
        assertEquals("carol", annoncees.get(2).ancienMeneur()); // carol, elle, est surenchérie
    }

    @Test
    @DisplayName("Offre manuelle au-dessus du maximum : l'automatique ne peut plus répondre")
    void offreManuelleAuDessus() throws Exception {
        gestionnaire.definirEnchereAuto("bob", id, tnd("200"));
        List<ResultatOffre> r = gestionnaire.placerOffreAvecReponses("carol", id, tnd("250"));
        assertEquals(1, r.size());
        assertEquals("carol", r.getFirst().apres().meneur());
        assertEquals("bob", r.getFirst().ancienMeneur()); // bob sera notifié
    }

    @Test
    @DisplayName("Duel : le plus haut maximum gagne au maximum de l'autre + un pas")
    void duel() throws Exception {
        gestionnaire.definirEnchereAuto("bob", id, tnd("200"));
        EtatEnchere apres = gestionnaire.definirEnchereAuto("carol", id, tnd("300"));
        assertEquals("carol", apres.meneur());
        assertMontant("205", apres.prixActuel());
    }

    @Test
    @DisplayName("Duel serré : le gagnant est plafonné à son propre maximum")
    void duelPlafonne() throws Exception {
        gestionnaire.definirEnchereAuto("bob", id, tnd("200"));
        EtatEnchere apres = gestionnaire.definirEnchereAuto("carol", id, tnd("202"));
        assertEquals("carol", apres.meneur());
        assertMontant("202", apres.prixActuel()); // 200 + 5 = 205 > 202 → plafonné à 202
    }

    @Test
    @DisplayName("Duel à égalité : le premier inscrit garde la tête")
    void duelEgalite() throws Exception {
        gestionnaire.definirEnchereAuto("bob", id, tnd("200"));
        EtatEnchere apres = gestionnaire.definirEnchereAuto("carol", id, tnd("200"));
        assertEquals("bob", apres.meneur());
        assertMontant("200", apres.prixActuel());
    }

    @Test
    @DisplayName("Meneur qui relève son maximum : aucune nouvelle offre, l'état public ne change pas")
    void meneurReleveSonMaximum() throws Exception {
        gestionnaire.definirEnchereAuto("bob", id, tnd("200"));
        long versionAvant = gestionnaire.consulterEnchere(id).version();
        EtatEnchere apres = gestionnaire.definirEnchereAuto("bob", id, tnd("500"));
        assertEquals(versionAvant, apres.version());
        assertMontant("500", apres.maximaAuto().get("bob"));
    }

    @Test
    @DisplayName("Refus : vendeur, maximum trop bas, enchère terminée")
    void refus() throws Exception {
        assertEquals(RaisonRefus.PROPRE_ENCHERE, assertThrows(OffreRefuseeException.class,
                () -> gestionnaire.definirEnchereAuto("vendeur", id, tnd("500"))).getRaison());
        gestionnaire.placerOffre("bob", id, tnd("150"));
        OffreRefuseeException tropBas = assertThrows(OffreRefuseeException.class,
                () -> gestionnaire.definirEnchereAuto("carol", id, tnd("154")));
        assertEquals(RaisonRefus.MONTANT_TROP_BAS, tropBas.getRaison());
        assertMontant("155", tropBas.getMinimumProchaineOffre());
        horloge.avancerSecondes(600);
        assertEquals(RaisonRefus.ENCHERE_TERMINEE, assertThrows(OffreRefuseeException.class,
                () -> gestionnaire.definirEnchereAuto("carol", id, tnd("500"))).getRaison());
    }

    @Test
    @DisplayName("Chaîne de trois automatiques puis offre manuelle : historique toujours valide")
    void chaineComplete() throws Exception {
        gestionnaire.definirEnchereAuto("bob", id, tnd("180"));
        gestionnaire.definirEnchereAuto("carol", id, tnd("260"));
        gestionnaire.definirEnchereAuto("dave", id, tnd("240"));
        EtatEnchere avant = gestionnaire.consulterEnchere(id);
        assertEquals("carol", avant.meneur());
        assertMontant("245", avant.prixActuel()); // dave (240) battu : 240 + 5

        gestionnaire.placerOffre("eve", id, tnd("250"));    // carol (260) répond à 255
        EtatEnchere apres = gestionnaire.consulterEnchere(id);
        assertEquals("carol", apres.meneur());
        assertMontant("255", apres.prixActuel());
        verifierHistorique(apres);
        assertNull(apres.maximaAuto().get("eve"));
    }

    @RepeatedTest(20)
    @DisplayName("30 threads mélangeant offres manuelles et automatiques : invariants respectés")
    void concurrence() throws Exception {
        int threads = 30;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch partez = new CountDownLatch(1);
        List<Future<?>> futurs = new ArrayList<>();
        Random hasard = new Random();
        try {
            for (int i = 0; i < threads; i++) {
                String pseudo = "u" + i;
                BigDecimal montant = BigDecimal.valueOf(100 + hasard.nextInt(400));
                boolean auto = i % 3 == 0;
                futurs.add(pool.submit(() -> {
                    partez.await();
                    try {
                        if (auto) {
                            gestionnaire.definirEnchereAuto(pseudo, id, montant);
                        } else {
                            gestionnaire.placerOffre(pseudo, id, montant);
                        }
                    } catch (OffreRefuseeException attendu) {
                        // trop bas : issue normale
                    }
                    return null;
                }));
            }
            partez.countDown();
            for (Future<?> f : futurs) {
                f.get(10, TimeUnit.SECONDS);
            }
        } finally {
            pool.shutdownNow();
        }
        EtatEnchere fin = gestionnaire.consulterEnchere(id);
        verifierHistorique(fin);
        assertEquals(1 + fin.nombreOffres(), fin.version());
        // Les événements sont sortis dans l'ordre exact des offres
        List<Long> versions = publicateur.evenements().stream()
                .filter(e -> e.type().equals("OFFRE")).map(PublicateurEnregistreur.Evenement::version).toList();
        for (int i = 0; i < versions.size(); i++) {
            assertEquals(i + 2L, versions.get(i));
        }
        // Aucun automatique encore capable de battre le meneur n'est resté sans répondre
        BigDecimal minimum = fin.minimumProchaineOffre();
        fin.maximaAuto().forEach((pseudo, max) -> assertTrue(
                pseudo.equals(fin.meneur()) || max.compareTo(minimum) < 0,
                pseudo + " (max " + max + ") aurait dû répondre ; meneur " + fin.meneur() + " à " + fin.prixActuel()));
    }

    /** Chaque offre dépasse la précédente d'au moins un pas ; le meneur est l'auteur de la dernière. */
    private static void verifierHistorique(EtatEnchere e) {
        List<Offre> offres = e.offres();
        for (int i = 1; i < offres.size(); i++) {
            BigDecimal minimum = offres.get(i - 1).montant().add(e.pas());
            assertTrue(offres.get(i).montant().compareTo(minimum) >= 0, "historique invalide : " + offres);
        }
        if (!offres.isEmpty()) {
            assertEquals(offres.getLast().encherisseur(), e.meneur());
        }
    }
}

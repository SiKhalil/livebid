package tn.fss.livebid.serveur.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Random;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.IntFunction;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.RepeatedTest;

import tn.fss.livebid.commun.exception.OffreRefuseeException;
import tn.fss.livebid.commun.exception.RaisonRefus;
import tn.fss.livebid.serveur.config.ParametresEncheres;
import tn.fss.livebid.serveur.domaine.EtatEnchere;
import tn.fss.livebid.serveur.domaine.Offre;
import tn.fss.livebid.serveur.domaine.ResultatOffre;
import tn.fss.livebid.serveur.support.HorlogeManuelle;
import tn.fss.livebid.serveur.support.PublicateurEnregistreur;

/**
 * Preuve que des offres SIMULTANÉES ne corrompent jamais une enchère.
 *
 * <p>Chaque test lance plusieurs dizaines de threads (comme autant d'appels RMI parallèles),
 * les bloque derrière un {@link CountDownLatch}, puis les libère tous au même instant pour
 * maximiser les collisions. Chaque test est répété 50 fois : un bug de concurrence ne se
 * montre pas forcément à chaque exécution.</p>
 */
class OffresConcurrentesTest {

    private static final int THREADS = 50;
    private static final BigDecimal PAS = new BigDecimal("5");

    private PublicateurEnregistreur publicateur;
    private GestionnaireEncheres gestionnaire;
    private long idEnchere;

    @BeforeEach
    void preparer() throws Exception {
        publicateur = new PublicateurEnregistreur();
        gestionnaire = new GestionnaireEncheres(new HorlogeManuelle(1_000_000), ParametresEncheres.parDefaut(),
                publicateur);
        idEnchere = gestionnaire.creerEnchere("vendeur", ReglesEnchereTest.demande("100", "5", null, 600)).id();
    }

    /** Résultat d'une tentative : l'offre acceptée, ou la raison du refus. */
    private record Tentative(ResultatOffre acceptee, RaisonRefus refus) {
    }

    @RepeatedTest(50)
    @DisplayName("50 offres IDENTIQUES au même instant : exactement une est acceptée")
    void offresIdentiquesSimultanees() throws Exception {
        List<Tentative> tentatives = lancerSimultanement(i -> new BigDecimal("100"));

        long acceptees = tentatives.stream().filter(t -> t.acceptee() != null).count();
        assertEquals(1, acceptees, "une seule offre de 100 peut gagner la course");
        assertTrue(tentatives.stream().filter(t -> t.refus() != null)
                .allMatch(t -> t.refus() == RaisonRefus.MONTANT_TROP_BAS));
        assertEquals(1, gestionnaire.consulterEnchere(idEnchere).offres().size());
    }

    @RepeatedTest(50)
    @DisplayName("50 offres ALÉATOIRES au même instant : tous les invariants tiennent")
    void offresAleatoiresSimultanees() throws Exception {
        Random hasard = new Random();
        List<BigDecimal> montants = new ArrayList<>();
        for (int i = 0; i < THREADS; i++) {
            montants.add(BigDecimal.valueOf(100 + hasard.nextInt(201))); // 100 à 300 TND
        }
        List<Tentative> tentatives = lancerSimultanement(montants::get);

        List<ResultatOffre> acceptees = tentatives.stream().map(Tentative::acceptee).filter(Objects::nonNull).toList();
        EtatEnchere etatFinal = gestionnaire.consulterEnchere(idEnchere);
        List<Offre> historique = etatFinal.offres();

        // 1) Aucune offre perdue ni inventée
        assertEquals(THREADS, tentatives.size());
        assertEquals(acceptees.size(), historique.size());
        // 2) Chaque offre acceptée dépasse la précédente d'au moins un pas
        for (int i = 1; i < historique.size(); i++) {
            BigDecimal minimum = historique.get(i - 1).montant().add(PAS);
            assertTrue(historique.get(i).montant().compareTo(minimum) >= 0, "historique non croissant : " + historique);
        }
        // 3) Le prix final est la plus haute offre acceptée, et le meneur en est l'auteur
        BigDecimal max = acceptees.stream().map(r -> r.apres().prixActuel())
                .max(BigDecimal::compareTo).orElseThrow();
        assertEquals(0, max.compareTo(etatFinal.prixActuel()));
        assertEquals(historique.getLast().encherisseur(), etatFinal.meneur());
        // 4) Une version par changement : 1 (création) + nombre d'offres acceptées
        assertEquals(1 + acceptees.size(), etatFinal.version());
        // 5) Les événements sont sortis dans l'ordre exact d'acceptation (versions 2, 3, 4…)
        List<Long> versions = publicateur.evenements().stream()
                .filter(e -> e.type().equals("OFFRE")).map(PublicateurEnregistreur.Evenement::version).toList();
        for (int i = 0; i < versions.size(); i++) {
            assertEquals(i + 2L, versions.get(i), "événements dans le désordre : " + versions);
        }
        // 6) Les refus sont tous des « montant trop bas »
        assertTrue(tentatives.stream().filter(t -> t.refus() != null)
                .allMatch(t -> t.refus() == RaisonRefus.MONTANT_TROP_BAS));
    }

    /**
     * Lance {@value #THREADS} enchérisseurs différents, les libère au même instant,
     * et renvoie le résultat de chacun.
     */
    private List<Tentative> lancerSimultanement(IntFunction<BigDecimal> montantDe) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(THREADS);
        CountDownLatch prets = new CountDownLatch(THREADS);
        CountDownLatch partez = new CountDownLatch(1);
        try {
            List<Future<Tentative>> futurs = new ArrayList<>();
            for (int i = 0; i < THREADS; i++) {
                String encherisseur = "encherisseur" + i;
                BigDecimal montant = montantDe.apply(i);
                Callable<Tentative> tache = () -> {
                    prets.countDown();
                    partez.await();                       // tous attendent le signal…
                    try {
                        return new Tentative(gestionnaire.placerOffre(encherisseur, idEnchere, montant), null);
                    } catch (OffreRefuseeException e) {
                        return new Tentative(null, e.getRaison());
                    }
                };
                futurs.add(pool.submit(tache));
            }
            prets.await();
            partez.countDown();                           // …et partent ensemble
            List<Tentative> resultats = new ArrayList<>();
            for (Future<Tentative> f : futurs) {
                resultats.add(f.get(10, TimeUnit.SECONDS));
            }
            return resultats;
        } finally {
            pool.shutdownNow();
        }
    }
}

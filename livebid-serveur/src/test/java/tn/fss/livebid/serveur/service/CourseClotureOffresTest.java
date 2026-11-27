package tn.fss.livebid.serveur.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.RepeatedTest;

import tn.fss.livebid.commun.exception.OffreRefuseeException;
import tn.fss.livebid.serveur.config.ParametresEncheres;
import tn.fss.livebid.serveur.domaine.EtatEnchere;
import tn.fss.livebid.serveur.domaine.ResultatCloture;
import tn.fss.livebid.serveur.domaine.StatutEnchere;
import tn.fss.livebid.serveur.support.HorlogeManuelle;
import tn.fss.livebid.serveur.support.PublicateurEnregistreur;

/**
 * Course entre des offres de dernière milliseconde et la minuterie de clôture.
 *
 * <p>L'horloge est placée 1 ms avant l'échéance. Vingt enchérisseurs et la minuterie partent
 * en même temps ; la minuterie avance d'abord l'horloge jusqu'à l'échéance puis tente de
 * clore. Selon qui obtient le verrou en premier, deux issues sont possibles, et toutes les
 * deux doivent être cohérentes :</p>
 * <ul>
 *   <li>une offre passe avant l'échéance → l'anti-sniping prolonge → la minuterie ne clôt pas ;</li>
 *   <li>la minuterie passe d'abord → enchère close sans offre → toutes les offres sont refusées.</li>
 * </ul>
 * <p>Ce qui ne doit JAMAIS arriver : une offre acceptée après la clôture.</p>
 */
class CourseClotureOffresTest {

    private static final int ENCHERISSEURS = 20;

    @RepeatedTest(50)
    @DisplayName("Offres et clôture simultanées : jamais d'offre acceptée après la clôture")
    void offresContreMinuterie() throws Exception {
        HorlogeManuelle horloge = new HorlogeManuelle(1_000_000);
        PublicateurEnregistreur publicateur = new PublicateurEnregistreur();
        GestionnaireEncheres gestionnaire = new GestionnaireEncheres(horloge, ParametresEncheres.parDefaut(), publicateur);
        long id = gestionnaire.creerEnchere("vendeur", ReglesEnchereTest.demande("100", "5", null, 60)).id();
        long finOrigine = gestionnaire.consulterEnchere(id).fin();
        horloge.regler(finOrigine - 1);

        ExecutorService pool = Executors.newFixedThreadPool(ENCHERISSEURS + 1);
        CountDownLatch partez = new CountDownLatch(1);
        List<Future<?>> futurs = new ArrayList<>();
        try {
            for (int i = 0; i < ENCHERISSEURS; i++) {
                String encherisseur = "encherisseur" + i;
                BigDecimal montant = BigDecimal.valueOf(100 + 5L * i);
                futurs.add(pool.submit(() -> {
                    partez.await();
                    try {
                        gestionnaire.placerOffre(encherisseur, id, montant);
                    } catch (OffreRefuseeException attendu) {
                        // trop bas, ou enchère close : deux issues normales
                    }
                    return null;
                }));
            }
            futurs.add(pool.submit(() -> {
                partez.await();
                horloge.regler(finOrigine);   // l'échéance d'origine est atteinte
                gestionnaire.cloturerEncheresExpirees();
                return null;
            }));
            partez.countDown();
            for (Future<?> f : futurs) {
                f.get(10, TimeUnit.SECONDS);
            }
        } finally {
            pool.shutdownNow();
        }

        // Aucun événement OFFRE après un événement CLOTUREE
        List<PublicateurEnregistreur.Evenement> evenements = publicateur.evenements();
        boolean close = false;
        for (PublicateurEnregistreur.Evenement e : evenements) {
            if (e.type().equals("CLOTUREE")) {
                close = true;
            } else if (e.type().equals("OFFRE")) {
                assertTrue(!close, "offre acceptée APRÈS la clôture : " + evenements);
            }
        }

        EtatEnchere etat = gestionnaire.consulterEnchere(id);
        if (etat.statut() == StatutEnchere.CLOTUREE) {
            assertTrue(etat.offres().isEmpty(), "close à l'échéance d'origine, donc sans offre");
        } else {
            assertTrue(etat.nombreProlongations() >= 1, "ouverte uniquement grâce à une prolongation");
            // On laisse passer le temps : la clôture désigne le dernier meneur
            horloge.avancerSecondes(20);
            assertEquals(1, gestionnaire.cloturerEncheresExpirees());
            ResultatCloture r = publicateur.clotures().getLast();
            assertEquals(etat.meneur(), r.gagnant());
        }

        // Les versions publiées sont strictement croissantes
        List<PublicateurEnregistreur.Evenement> tous = publicateur.evenements();
        for (int i = 1; i < tous.size(); i++) {
            assertTrue(tous.get(i).version() > tous.get(i - 1).version());
        }
    }
}

package tn.fss.livebid.client.outils;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import tn.fss.livebid.client.distant.PasserelleRmi;
import tn.fss.livebid.client.messagerie.AbonneEvenements;
import tn.fss.livebid.commun.dto.DemandeNouvelleEnchere;
import tn.fss.livebid.commun.dto.DetailsEnchere;
import tn.fss.livebid.commun.evenement.EvenementEnchere;
import tn.fss.livebid.commun.evenement.NotificationUtilisateur;
import tn.fss.livebid.commun.exception.OffreRefuseeException;
import tn.fss.livebid.commun.messagerie.LocalisateurJndi;

/**
 * Outil de DÉVELOPPEMENT (sources de test) : test de charge contre un vrai serveur et un vrai
 * broker. N enchérisseurs (un thread et une connexion RMI chacun) visent 3 enchères en même
 * temps ; M observateurs abonnés au Topic vérifient qu'ils reçoivent TOUS les événements, sans
 * trou et dans l'ordre.
 *
 * <p>Usage : {@code OutilCharge [encherisseurs=20] [offresParEncherisseur=50] [observateurs=5]}.</p>
 */
public final class OutilCharge {

    private OutilCharge() {
    }

    public static void main(String[] args) throws Exception {
        int encherisseurs = args.length > 0 ? Integer.parseInt(args[0]) : 20;
        int offresChacun = args.length > 1 ? Integer.parseInt(args[1]) : 50;
        int nbObservateurs = args.length > 2 ? Integer.parseInt(args[2]) : 5;

        // 1) Observateurs JMS, abonnés AVANT la création des enchères
        List<Map<Long, List<Long>>> recus = new ArrayList<>();
        List<AbonneEvenements> observateurs = new ArrayList<>();
        for (int i = 0; i < nbObservateurs; i++) {
            Map<Long, List<Long>> versions = new ConcurrentHashMap<>();
            recus.add(versions);
            AbonneEvenements a = new AbonneEvenements(new LocalisateurJndi(), "observateur" + i,
                    new AbonneEvenements.Ecouteur() {
                        @Override
                        public void evenementRecu(EvenementEnchere e) {
                            versions.computeIfAbsent(e.enchere().id(), k -> Collections.synchronizedList(new ArrayList<>()))
                                    .add(e.enchere().version());
                        }

                        @Override
                        public void notificationRecue(NotificationUtilisateur n) {
                        }
                    });
            a.demarrer();
            observateurs.add(a);
        }

        // 2) Trois enchères (pas de 1 TND, 10 minutes)
        PasserelleRmi vendeur = new PasserelleRmi("localhost", 1099);
        vendeur.connecter("vendeurCharge");
        long[] ids = new long[3];
        for (int i = 0; i < 3; i++) {
            ids[i] = vendeur.creerEnchere(new DemandeNouvelleEnchere("Lot de charge " + (i + 1), "",
                    BigDecimal.ONE, BigDecimal.ONE, null, 600)).resume().id();
        }

        // 3) Enchérisseurs : lire le minimum puis offrir un peu plus, en boucle, tous en même temps
        AtomicInteger acceptees = new AtomicInteger();
        AtomicInteger refusees = new AtomicInteger();
        AtomicInteger erreurs = new AtomicInteger();
        List<Long> latences = Collections.synchronizedList(new ArrayList<>());
        ExecutorService pool = Executors.newFixedThreadPool(encherisseurs);
        CountDownLatch partez = new CountDownLatch(1);
        List<PasserelleRmi> passerelles = Collections.synchronizedList(new ArrayList<>());
        for (int t = 0; t < encherisseurs; t++) {
            String pseudo = "charge" + t;
            pool.submit(() -> {
                PasserelleRmi p = new PasserelleRmi("localhost", 1099);
                passerelles.add(p);
                try {
                    p.connecter(pseudo);
                    partez.await();
                    for (int k = 0; k < offresChacun; k++) {
                        long id = ids[ThreadLocalRandom.current().nextInt(ids.length)];
                        DetailsEnchere d = p.consulterEnchere(id);
                        BigDecimal montant = d.resume().minimumProchaineOffre()
                                .add(BigDecimal.valueOf(ThreadLocalRandom.current().nextInt(3)));
                        long debut = System.nanoTime();
                        try {
                            p.placerOffre(id, montant);
                            acceptees.incrementAndGet();
                        } catch (OffreRefuseeException refus) {
                            refusees.incrementAndGet(); // quelqu'un est passé avant : normal
                        }
                        latences.add((System.nanoTime() - debut) / 1_000);
                    }
                } catch (Exception e) {
                    erreurs.incrementAndGet();
                    System.err.println(pseudo + " : " + e);
                }
                return null;
            });
        }
        long debut = System.currentTimeMillis();
        partez.countDown();
        pool.shutdown();
        pool.awaitTermination(5, TimeUnit.MINUTES);
        long duree = System.currentTimeMillis() - debut;
        Thread.sleep(2000); // laisse arriver les derniers événements

        // 4) Vérification : chaque observateur a reçu 1, 2, 3 … version finale, sans trou ni désordre
        int incoherences = 0;
        for (long id : ids) {
            long versionFinale = vendeur.consulterEnchere(id).resume().version();
            for (int o = 0; o < recus.size(); o++) {
                List<Long> v = new ArrayList<>(recus.get(o).getOrDefault(id, List.of()));
                boolean complet = v.size() == versionFinale;
                for (int i = 0; complet && i < v.size(); i++) {
                    complet = v.get(i) == i + 1;
                }
                if (!complet) {
                    incoherences++;
                    System.out.println("  ✗ observateur " + o + ", enchère " + id + " : reçu " + v.size()
                            + " événements, attendu " + versionFinale);
                }
            }
            System.out.println("Enchère " + id + " : version finale " + versionFinale + " ("
                    + (versionFinale - 1) + " offres acceptées)");
        }

        List<Long> tri = new ArrayList<>(latences);
        Collections.sort(tri);
        System.out.println("---------------------------------------------------------------");
        System.out.println(encherisseurs + " enchérisseurs × " + offresChacun + " tentatives = "
                + (acceptees.get() + refusees.get()) + " offres en " + duree + " ms");
        System.out.println("acceptées " + acceptees.get() + " · refusées (course perdue) " + refusees.get()
                + " · erreurs " + erreurs.get());
        System.out.printf("placerOffre (RMI aller-retour) : médiane %.1f ms · 95e centile %.1f ms · max %.1f ms%n",
                tri.get(tri.size() / 2) / 1000.0, tri.get((int) (tri.size() * 0.95)) / 1000.0,
                tri.getLast() / 1000.0);
        System.out.println(nbObservateurs + " observateurs JMS : "
                + (incoherences == 0 ? "TOUS les événements reçus, dans l'ordre, sans trou ✓"
                                     : incoherences + " incohérence(s) ✗"));

        passerelles.forEach(PasserelleRmi::close);
        vendeur.close();
        observateurs.forEach(AbonneEvenements::close);
        System.exit(incoherences == 0 && erreurs.get() == 0 ? 0 : 1);
    }
}

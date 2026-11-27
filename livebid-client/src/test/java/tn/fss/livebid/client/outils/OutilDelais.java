package tn.fss.livebid.client.outils;

import java.math.BigDecimal;
import java.net.ServerSocket;
import java.rmi.registry.LocateRegistry;
import java.rmi.registry.Registry;
import java.rmi.server.UnicastRemoteObject;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import javafx.application.Platform;

import tn.fss.livebid.client.distant.PasserelleRmi;
import tn.fss.livebid.client.distant.ServeurIndisponibleException;
import tn.fss.livebid.client.service.ServicesClient;
import tn.fss.livebid.commun.distant.ServiceEncheres;
import tn.fss.livebid.commun.dto.DemandeNouvelleEnchere;
import tn.fss.livebid.commun.dto.DetailsEnchere;
import tn.fss.livebid.commun.dto.InfosSession;
import tn.fss.livebid.commun.dto.RecuEnchereAuto;
import tn.fss.livebid.commun.dto.RecuOffre;
import tn.fss.livebid.commun.dto.ResumeEnchere;

/**
 * Outil de DÉVELOPPEMENT (sources de test) : mesure les délais de garde face à un serveur
 * <b>bloqué</b> (il accepte la connexion mais ne répond jamais), le cas le plus traître.
 *
 * <ol>
 *   <li>Une offre envoyée à un serveur bloqué doit échouer en ~15 s (délai de réponse RMI).</li>
 *   <li>La fermeture de l'application doit rendre la main en ~3 s même si la déconnexion bloque.</li>
 * </ol>
 */
public final class OutilDelais {

    private OutilDelais() {
    }

    /** Faux serveur : répond à la connexion, puis se bloque sur les offres et la déconnexion. */
    static final class ServeurBloque implements ServiceEncheres {
        @Override
        public InfosSession connecter(String pseudo) {
            return new InfosSession("jeton", pseudo, System.currentTimeMillis(), "instance-test");
        }

        @Override
        public void signalerPresence(String jeton) {
        }

        @Override
        public void deconnecter(String jeton) {
            dormir();
        }

        @Override
        public DetailsEnchere creerEnchere(String jeton, DemandeNouvelleEnchere demande) {
            throw new UnsupportedOperationException();
        }

        @Override
        public List<ResumeEnchere> listerEncheres(String jeton) {
            return List.of();
        }

        @Override
        public DetailsEnchere consulterEnchere(String jeton, long idEnchere) {
            throw new UnsupportedOperationException();
        }

        @Override
        public RecuOffre placerOffre(String jeton, long idEnchere, BigDecimal montant) {
            dormir();
            return null;
        }

        @Override
        public RecuEnchereAuto definirEnchereAuto(String jeton, long idEnchere, BigDecimal maximum) {
            throw new UnsupportedOperationException();
        }

        private static void dormir() {
            try {
                Thread.sleep(120_000); // « bloqué »
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }

    public static void main(String[] args) throws Exception {
        int port;
        try (ServerSocket s = new ServerSocket(0)) {
            port = s.getLocalPort();
        }
        Registry registre = LocateRegistry.createRegistry(port);
        ServeurBloque serveur = new ServeurBloque();
        registre.rebind(ServiceEncheres.NOM_SERVICE, UnicastRemoteObject.exportObject(serveur, 0));

        // 1) Offre vers un serveur bloqué
        PasserelleRmi passerelle = new PasserelleRmi("localhost", port);
        passerelle.connecter("alice");
        long debut = System.currentTimeMillis();
        try {
            passerelle.placerOffre(1, BigDecimal.TEN);
            System.out.println("✗ l'appel a abouti (inattendu)");
        } catch (ServeurIndisponibleException e) {
            System.out.printf("1) Offre vers un serveur bloqué : abandon après %.1f s → « %s »%n",
                    (System.currentTimeMillis() - debut) / 1000.0, e.getMessage());
        }

        // 2) Fermeture de l'application alors que la déconnexion bloque
        Platform.startup(() -> { });
        ServicesClient services = new ServicesClient();
        CountDownLatch connecte = new CountDownLatch(1);
        Platform.runLater(() -> services.connecter("localhost:" + port, "bob", connecte::countDown,
                m -> System.out.println("connexion : " + m)));
        connecte.await(30, TimeUnit.SECONDS);
        debut = System.currentTimeMillis();
        services.close();
        System.out.printf("2) Fermeture pendant une déconnexion bloquée : rendu la main après %.1f s%n",
                (System.currentTimeMillis() - debut) / 1000.0);

        Platform.exit();
        System.exit(0);
    }
}

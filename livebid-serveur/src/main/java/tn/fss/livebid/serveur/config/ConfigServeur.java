package tn.fss.livebid.serveur.config;

import java.time.Duration;

import tn.fss.livebid.commun.distant.ServiceEncheres;

/**
 * Configuration du serveur, lue depuis les propriétés système ({@code -Dnom=valeur}).
 *
 * <table>
 *   <caption>Propriétés reconnues</caption>
 *   <tr><td>{@code livebid.rmi.port}</td><td>port du registre RMI (défaut 1099)</td></tr>
 *   <tr><td>{@code livebid.rmi.portObjet}</td><td>port de l'objet distant exporté (défaut 1100).
 *       Fixé plutôt qu'aléatoire pour pouvoir l'ouvrir dans le pare-feu lors d'une démo
 *       sur deux machines.</td></tr>
 *   <tr><td>{@code java.rmi.server.hostname}</td><td>(propriété standard de Java) adresse IP
 *       que le serveur inscrit dans ses stubs ; à fixer sur l'IP du réseau local pour une démo
 *       sur deux machines.</td></tr>
 * </table>
 *
 * @param portRegistre      port du registre RMI
 * @param portObjet         port d'export de l'objet distant (0 = port choisi par le système)
 * @param parametres        règles des enchères
 * @param expirationSession durée sans signe de vie avant expiration d'une session
 * @param periodeCloture    fréquence de vérification des enchères expirées
 * @param periodeSessions   fréquence de vérification des sessions expirées
 */
public record ConfigServeur(int portRegistre,
                            int portObjet,
                            ParametresEncheres parametres,
                            Duration expirationSession,
                            Duration periodeCloture,
                            Duration periodeSessions) {

    public static ConfigServeur depuisProprietesSysteme() {
        return new ConfigServeur(
                Integer.getInteger("livebid.rmi.port", ServiceEncheres.PORT_REGISTRE_DEFAUT),
                Integer.getInteger("livebid.rmi.portObjet", 1100),
                ParametresEncheres.parDefaut(),
                Duration.ofSeconds(30),
                Duration.ofMillis(500),
                Duration.ofSeconds(5));
    }
}

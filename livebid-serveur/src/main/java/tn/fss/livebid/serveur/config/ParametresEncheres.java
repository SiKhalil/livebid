package tn.fss.livebid.serveur.config;

import java.time.Duration;
import java.util.Objects;

/**
 * Règles réglables des enchères, regroupées en un seul endroit.
 *
 * @param fenetreAntiSniping si une offre est acceptée alors qu'il reste MOINS que cette
 *                           durée, l'enchère est prolongée
 * @param prolongation       durée restante après une prolongation
 * @param dureeMin           durée minimale d'une enchère
 * @param dureeMax           durée maximale d'une enchère
 */
public record ParametresEncheres(Duration fenetreAntiSniping,
                                 Duration prolongation,
                                 Duration dureeMin,
                                 Duration dureeMax) {

    public ParametresEncheres {
        Objects.requireNonNull(fenetreAntiSniping, "fenetreAntiSniping");
        Objects.requireNonNull(prolongation, "prolongation");
        Objects.requireNonNull(dureeMin, "dureeMin");
        Objects.requireNonNull(dureeMax, "dureeMax");
        if (dureeMin.compareTo(dureeMax) > 0) {
            throw new IllegalArgumentException("dureeMin > dureeMax");
        }
    }

    /** Valeurs par défaut : fenêtre et prolongation de 10 s, durée de 30 s à 24 h. */
    public static ParametresEncheres parDefaut() {
        return new ParametresEncheres(Duration.ofSeconds(10), Duration.ofSeconds(10),
                Duration.ofSeconds(30), Duration.ofHours(24));
    }
}

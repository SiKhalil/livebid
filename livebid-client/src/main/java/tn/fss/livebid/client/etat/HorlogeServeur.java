package tn.fss.livebid.client.etat;

import javafx.animation.Animation;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.beans.property.LongProperty;
import javafx.beans.property.ReadOnlyLongProperty;
import javafx.beans.property.SimpleLongProperty;
import javafx.util.Duration;

/**
 * Heure du <b>serveur</b>, estimée côté client, rafraîchie toutes les 200 ms.
 *
 * <p>Les horloges des machines ne sont jamais parfaitement à l'heure. Le serveur est la seule
 * référence : à chaque réponse, il envoie son heure, et le client garde le décalage
 * « heure serveur − heure locale ». Les comptes à rebours sont calculés avec cette heure
 * estimée — ils ne servent qu'à l'affichage : c'est le serveur qui décide si une offre arrive
 * à temps.</p>
 *
 * <p>Un seul minuteur ({@link Timeline}) pour toute l'application : aucune requête réseau
 * n'est nécessaire pour faire défiler les comptes à rebours. À utiliser sur le thread JavaFX.</p>
 */
public final class HorlogeServeur {

    private final LongProperty maintenant = new SimpleLongProperty(System.currentTimeMillis());
    private final Timeline tic = new Timeline(new KeyFrame(Duration.millis(200), e -> rafraichir()));
    private long decalage;

    public HorlogeServeur() {
        tic.setCycleCount(Animation.INDEFINITE);
    }

    public void demarrer() {
        tic.play();
    }

    public void arreter() {
        tic.stop();
    }

    /** Recale l'horloge sur une heure envoyée par le serveur. */
    public void synchroniser(long heureServeur) {
        decalage = heureServeur - System.currentTimeMillis();
        rafraichir();
    }

    private void rafraichir() {
        maintenant.set(System.currentTimeMillis() + decalage);
    }

    /** Heure du serveur estimée (ms). */
    public long maintenant() {
        return maintenant.get();
    }

    /** Change toutes les 200 ms : les vues s'y abonnent pour rafraîchir les comptes à rebours. */
    public ReadOnlyLongProperty maintenantProperty() {
        return maintenant;
    }
}

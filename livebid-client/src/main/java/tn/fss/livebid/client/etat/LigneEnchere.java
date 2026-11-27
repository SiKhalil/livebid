package tn.fss.livebid.client.etat;

import java.math.BigDecimal;

import javafx.beans.property.BooleanProperty;
import javafx.beans.property.ObjectProperty;
import javafx.beans.property.ReadOnlyBooleanProperty;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.ReadOnlyStringProperty;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.beans.property.SimpleObjectProperty;
import javafx.beans.property.SimpleStringProperty;
import javafx.beans.property.StringProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;

import tn.fss.livebid.commun.dto.DetailsEnchere;
import tn.fss.livebid.commun.dto.ResumeEnchere;
import tn.fss.livebid.commun.dto.VueOffre;

/**
 * Ce que le client sait d'UNE enchère, sous forme de propriétés JavaFX observables : quand une
 * valeur change, les vues qui l'affichent se mettent à jour toutes seules.
 *
 * <p><b>Règle des versions</b> : une information n'est appliquée que si sa version est plus
 * récente que celle déjà connue. Peu importe l'ordre d'arrivée (réponse RMI, événement JMS),
 * on n'écrase jamais un état récent par un état plus ancien.</p>
 *
 * <p>Modifiée uniquement sur le thread JavaFX (pas de verrou nécessaire : confinement).</p>
 */
public final class LigneEnchere {

    private final long id;
    private final ObjectProperty<ResumeEnchere> resume = new SimpleObjectProperty<>();
    private final StringProperty description = new SimpleStringProperty("");
    private final ObjectProperty<BigDecimal> pas = new SimpleObjectProperty<>();
    private final ObservableList<VueOffre> historique = FXCollections.observableArrayList();
    private final BooleanProperty detailsCharges = new SimpleBooleanProperty(false);
    /** MON maximum d'enchère automatique (secret, connu de moi seul), ou {@code null}. */
    private final ObjectProperty<BigDecimal> monMaximumAuto = new SimpleObjectProperty<>();

    LigneEnchere(ResumeEnchere initial) {
        this.id = initial.id();
        this.resume.set(initial);
    }

    /** Applique un résumé s'il est plus récent. @return {@code true} s'il a été appliqué */
    boolean appliquer(ResumeEnchere r) {
        if (r.version() <= version()) {
            return false;
        }
        resume.set(r);
        return true;
    }

    /** Applique le détail complet (historique compris) s'il n'est pas plus ancien. */
    void appliquerDetails(DetailsEnchere d) {
        if (d.resume().version() < version()) {
            return; // réponse arrivée après un événement plus récent : on la redemandera
        }
        resume.set(d.resume());
        description.set(d.description());
        pas.set(d.pas());
        historique.setAll(d.offres());
        monMaximumAuto.set(d.monMaximumAuto());
        detailsCharges.set(true);
    }

    /** Nouvelle offre reçue en direct : ajoutée à l'historique s'il est déjà chargé. */
    void ajouterOffre(VueOffre offre) {
        if (detailsCharges.get()) {
            historique.add(offre);
        }
    }

    /** Un événement a été manqué : l'historique devra être rechargé par RMI. */
    void marquerDetailsPerimes() {
        detailsCharges.set(false);
    }

    public long getId() {
        return id;
    }

    public long version() {
        return resume.get().version();
    }

    public ResumeEnchere getResume() {
        return resume.get();
    }

    public ReadOnlyObjectProperty<ResumeEnchere> resumeProperty() {
        return resume;
    }

    public String getDescription() {
        return description.get();
    }

    public ReadOnlyStringProperty descriptionProperty() {
        return description;
    }

    /** Pas d'enchère, ou {@code null} tant que le détail n'a pas été chargé. */
    public BigDecimal getPas() {
        return pas.get();
    }

    public BigDecimal getMonMaximumAuto() {
        return monMaximumAuto.get();
    }

    public ReadOnlyObjectProperty<BigDecimal> monMaximumAutoProperty() {
        return monMaximumAuto;
    }

    public ObservableList<VueOffre> getHistorique() {
        return historique;
    }

    public boolean isDetailsCharges() {
        return detailsCharges.get();
    }

    public ReadOnlyBooleanProperty detailsChargesProperty() {
        return detailsCharges;
    }
}

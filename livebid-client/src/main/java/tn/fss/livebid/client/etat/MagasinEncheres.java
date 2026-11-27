package tn.fss.livebid.client.etat;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import javafx.beans.Observable;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;

import tn.fss.livebid.commun.dto.DetailsEnchere;
import tn.fss.livebid.commun.dto.ResumeEnchere;
import tn.fss.livebid.commun.evenement.EvenementEnchere;
import tn.fss.livebid.commun.evenement.TypeEvenement;

/**
 * Toutes les enchères connues du client : le « modèle » que les vues observent.
 *
 * <p>Deux sources l'alimentent : les <b>réponses RMI</b> (chargement, détail) et les
 * <b>événements JMS</b> (mises à jour en direct). Les deux passent par la même règle des
 * versions (voir {@link LigneEnchere}).</p>
 *
 * <p>La liste est créée avec un « extracteur » : quand le résumé d'une ligne change, la liste
 * le signale, ce qui re-filtre et re-trie automatiquement la vue du marché.</p>
 *
 * <p>Utilisé uniquement sur le thread JavaFX.</p>
 */
public final class MagasinEncheres {

    private final ObservableList<LigneEnchere> lignes =
            FXCollections.observableArrayList(ligne -> new Observable[] {ligne.resumeProperty()});
    private final Map<Long, LigneEnchere> parId = new HashMap<>();

    public ObservableList<LigneEnchere> lignes() {
        return lignes;
    }

    public Optional<LigneEnchere> trouver(long id) {
        return Optional.ofNullable(parId.get(id));
    }

    /** Résultat de {@code listerEncheres} (RMI). */
    public void charger(List<ResumeEnchere> encheres) {
        encheres.forEach(this::integrer);
    }

    /** Résultat de {@code consulterEnchere} ou {@code creerEnchere} (RMI). */
    public void appliquerDetails(DetailsEnchere details) {
        integrer(details.resume());
        parId.get(details.resume().id()).appliquerDetails(details);
    }

    /** Événement reçu en direct sur le Topic (JMS). */
    public void appliquer(EvenementEnchere evenement) {
        ResumeEnchere r = evenement.enchere();
        LigneEnchere ligne = parId.get(r.id());
        if (ligne == null) {
            integrer(r);
            return;
        }
        long versionAvant = ligne.version();
        if (ligne.appliquer(r) && evenement.type() == TypeEvenement.OFFRE_PLACEE && evenement.derniereOffre() != null) {
            if (r.version() == versionAvant + 1) {
                ligne.ajouterOffre(evenement.derniereOffre()); // cas normal : aucun événement manqué
            } else {
                ligne.marquerDetailsPerimes();                 // trou dans les versions : recharger
            }
        }
    }

    /** Après une coupure JMS : tous les historiques doivent être rechargés. */
    public void marquerDetailsPerimes() {
        lignes.forEach(LigneEnchere::marquerDetailsPerimes);
    }

    public void vider() {
        lignes.clear();
        parId.clear();
    }

    private void integrer(ResumeEnchere r) {
        LigneEnchere ligne = parId.get(r.id());
        if (ligne == null) {
            ligne = new LigneEnchere(r);
            parId.put(r.id(), ligne);
            lignes.add(ligne);
        } else {
            ligne.appliquer(r);
        }
    }
}

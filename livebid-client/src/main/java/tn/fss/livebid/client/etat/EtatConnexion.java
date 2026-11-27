package tn.fss.livebid.client.etat;

import javafx.beans.property.ObjectProperty;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.ReadOnlyStringProperty;
import javafx.beans.property.SimpleObjectProperty;
import javafx.beans.property.SimpleStringProperty;
import javafx.beans.property.StringProperty;

/**
 * État des deux liaisons réseau, affiché en permanence dans l'en-tête (voyants) et la barre
 * d'état. Utilisé sur le thread JavaFX.
 */
public final class EtatConnexion {

    /** État d'une liaison. */
    public enum Statut {
        EN_COURS, CONNECTE, DECONNECTE
    }

    private final ObjectProperty<Statut> rmi = new SimpleObjectProperty<>(Statut.DECONNECTE);
    private final ObjectProperty<Statut> jms = new SimpleObjectProperty<>(Statut.DECONNECTE);
    private final StringProperty message = new SimpleStringProperty("");

    public void setRmi(Statut statut) {
        rmi.set(statut);
    }

    public void setJms(Statut statut) {
        jms.set(statut);
    }

    public void setMessage(String texte) {
        message.set(texte);
    }

    public ReadOnlyObjectProperty<Statut> rmiProperty() {
        return rmi;
    }

    public ReadOnlyObjectProperty<Statut> jmsProperty() {
        return jms;
    }

    public ReadOnlyStringProperty messageProperty() {
        return message;
    }
}

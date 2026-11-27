package tn.fss.livebid.client.etat;

import javafx.beans.property.IntegerProperty;
import javafx.beans.property.ReadOnlyIntegerProperty;
import javafx.beans.property.SimpleIntegerProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;

import tn.fss.livebid.commun.evenement.NotificationUtilisateur;

/** Notifications privées reçues (la plus récente en premier). Utilisé sur le thread JavaFX. */
public final class MagasinNotifications {

    private final ObservableList<NotificationUtilisateur> notifications = FXCollections.observableArrayList();
    private final IntegerProperty nonLues = new SimpleIntegerProperty(0);

    public void ajouter(NotificationUtilisateur notification) {
        notifications.addFirst(notification);
        nonLues.set(nonLues.get() + 1);
    }

    public void toutMarquerLu() {
        nonLues.set(0);
    }

    public void vider() {
        notifications.clear();
        nonLues.set(0);
    }

    public ObservableList<NotificationUtilisateur> notifications() {
        return notifications;
    }

    public ReadOnlyIntegerProperty nonLuesProperty() {
        return nonLues;
    }
}

package tn.fss.livebid.commun.exception;

import java.io.Serial;

/**
 * Exception métier de base de LiveBid : le serveur a <b>refusé</b> une opération
 * (offre trop basse, enchère inconnue, formulaire invalide…).
 *
 * <p>À ne pas confondre avec {@link java.rmi.RemoteException}, qui signale une
 * <b>panne technique</b> (réseau, serveur arrêté). Les deux sont déclarées dans
 * l'interface distante : le client sait ainsi s'il doit afficher « refusé, voici
 * pourquoi » ou « problème de connexion ».</p>
 *
 * <p>Exception vérifiée (checked) et sérialisable : RMI la transporte du serveur
 * jusqu'au client appelant.</p>
 */
public class ExceptionLiveBid extends Exception {

    @Serial
    private static final long serialVersionUID = 1L;

    protected ExceptionLiveBid(String message) {
        super(message);
    }
}

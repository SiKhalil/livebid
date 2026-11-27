package tn.fss.livebid.client.distant;

import java.io.Serial;

/**
 * Panne <b>technique</b> côté client : serveur arrêté, injoignable, ou réseau coupé.
 *
 * <p>Elle enveloppe la {@link java.rmi.RemoteException} (ou {@link java.rmi.NotBoundException})
 * d'origine, pour que l'IHM n'ait jamais à connaître RMI. À distinguer des refus métier
 * (offre trop basse…), qui restent des exceptions du module commun.</p>
 */
public class ServeurIndisponibleException extends Exception {

    @Serial
    private static final long serialVersionUID = 1L;

    public ServeurIndisponibleException(String message, Throwable cause) {
        super(message, cause);
    }
}

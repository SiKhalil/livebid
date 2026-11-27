package tn.fss.livebid.client;

import javafx.application.Application;

/**
 * Lanceur à utiliser depuis IntelliJ (bouton ▶).
 *
 * <p>Pourquoi une classe séparée ? Si la classe « main » hérite elle-même de
 * {@link Application} et que JavaFX est sur le classpath (projet non modulaire),
 * Java refuse de démarrer (« JavaFX runtime components are missing »).
 * Un main dans une classe qui n'hérite PAS d'Application contourne ce contrôle.</p>
 */
public final class LanceurClient {

    private LanceurClient() {
    }

    public static void main(String[] args) {
        Application.launch(ApplicationClient.class, args);
    }
}

package tn.fss.livebid.serveur.service;

import java.time.Clock;
import java.time.Duration;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Pattern;

import tn.fss.livebid.commun.exception.PseudoDejaUtiliseException;
import tn.fss.livebid.commun.exception.SessionInvalideException;
import tn.fss.livebid.commun.exception.ValidationException;

/**
 * Sessions des utilisateurs connectés.
 *
 * <h2>Pourquoi des sessions avec RMI ?</h2>
 * <p>RMI ne garde pas de « connexion » visible par l'application : le serveur ne sait pas
 * qu'un client a planté. On remplace donc la connexion par un <b>bail</b> (lease) : le client
 * envoie un signe de vie toutes les 10 s ; sans signe de vie pendant 30 s, la session expire
 * et le pseudo redevient libre. C'est un détecteur de pannes classique des systèmes répartis.</p>
 *
 * <h2>Concurrence</h2>
 * <p>Deux tables concurrentes : par pseudo (unicité) et par jeton (vérification rapide).
 * La réservation d'un pseudo utilise {@link ConcurrentHashMap#compute}, qui est atomique
 * pour une clé : deux clients qui demandent « alice » au même instant ne peuvent pas
 * l'obtenir tous les deux.</p>
 */
public final class GestionnaireSessions {

    private static final Pattern PSEUDO_VALIDE = Pattern.compile("[A-Za-z0-9_]{3,20}");

    /** Une session : pseudo, jeton secret et heure du dernier signe de vie. */
    private static final class Session {
        final String pseudo;
        final String jeton;
        /** volatile : écrite par un thread RMI, lue par la minuterie d'expiration. */
        volatile long derniereActivite;

        Session(String pseudo, String jeton, long maintenant) {
            this.pseudo = pseudo;
            this.jeton = jeton;
            this.derniereActivite = maintenant;
        }

        boolean estExpiree(long maintenant, long expirationMs) {
            return maintenant - derniereActivite > expirationMs;
        }
    }

    private final ConcurrentMap<String, Session> parPseudo = new ConcurrentHashMap<>();
    private final ConcurrentMap<String, Session> parJeton = new ConcurrentHashMap<>();
    private final Clock horloge;
    private final long expirationMs;

    public GestionnaireSessions(Clock horloge, Duration expiration) {
        this.horloge = Objects.requireNonNull(horloge, "horloge");
        this.expirationMs = expiration.toMillis();
    }

    /**
     * Ouvre une session pour ce pseudo.
     *
     * @return le jeton de la nouvelle session
     * @throws ValidationException        pseudo mal formé
     * @throws PseudoDejaUtiliseException pseudo déjà utilisé par une session encore active
     */
    public String ouvrirSession(String pseudo) throws ValidationException, PseudoDejaUtiliseException {
        if (pseudo == null || !PSEUDO_VALIDE.matcher(pseudo).matches()) {
            throw new ValidationException("pseudo",
                    "Pseudo invalide : 3 à 20 caractères (lettres, chiffres ou _).");
        }
        long maintenant = horloge.millis();
        Session nouvelle = new Session(pseudo, UUID.randomUUID().toString(), maintenant);
        AtomicReference<Session> remplacee = new AtomicReference<>();

        // compute = opération ATOMIQUE pour la clé "pseudo"
        Session retenue = parPseudo.compute(pseudo, (cle, actuelle) -> {
            if (actuelle != null && !actuelle.estExpiree(maintenant, expirationMs)) {
                return actuelle;               // pseudo pris par une session vivante
            }
            remplacee.set(actuelle);           // libre, ou ancienne session expirée
            return nouvelle;
        });
        if (retenue != nouvelle) {
            throw new PseudoDejaUtiliseException(pseudo);
        }
        if (remplacee.get() != null) {
            parJeton.remove(remplacee.get().jeton);
        }
        parJeton.put(nouvelle.jeton, nouvelle);
        return nouvelle.jeton;
    }

    /**
     * Vérifie un jeton et compte l'appel comme un signe de vie.
     *
     * @return le pseudo associé au jeton
     * @throws SessionInvalideException jeton inconnu ou session expirée
     */
    public String verifier(String jeton) throws SessionInvalideException {
        Session session = jeton == null ? null : parJeton.get(jeton);
        if (session == null) {
            throw new SessionInvalideException();
        }
        long maintenant = horloge.millis();
        if (session.estExpiree(maintenant, expirationMs)) {
            supprimer(session);
            throw new SessionInvalideException();
        }
        session.derniereActivite = maintenant;
        return session.pseudo;
    }

    /** Ferme la session (déconnexion volontaire). Sans effet si le jeton est inconnu. */
    public void fermerSession(String jeton) {
        Session session = jeton == null ? null : parJeton.get(jeton);
        if (session != null) {
            supprimer(session);
        }
    }

    /**
     * Supprime les sessions sans signe de vie depuis trop longtemps. Appelée régulièrement
     * par la {@link MinuterieServeur}.
     *
     * @return le nombre de sessions expirées
     */
    public int expirerSessionsInactives() {
        long maintenant = horloge.millis();
        int expirees = 0;
        for (Session session : parJeton.values()) {
            if (session.estExpiree(maintenant, expirationMs)) {
                supprimer(session);
                expirees++;
            }
        }
        return expirees;
    }

    /** Nombre de sessions ouvertes (pour les journaux et les tests). */
    public int nombreSessions() {
        return parJeton.size();
    }

    /** remove(clé, valeur) : ne supprime que si c'est toujours CETTE session (pas une plus récente). */
    private void supprimer(Session session) {
        parJeton.remove(session.jeton, session);
        parPseudo.remove(session.pseudo, session);
    }
}

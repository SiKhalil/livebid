package tn.fss.livebid.serveur.service;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.atomic.AtomicLong;

import tn.fss.livebid.commun.dto.DemandeNouvelleEnchere;
import tn.fss.livebid.commun.exception.EnchereIntrouvableException;
import tn.fss.livebid.commun.exception.OffreRefuseeException;
import tn.fss.livebid.commun.exception.RaisonRefus;
import tn.fss.livebid.commun.exception.ValidationException;
import tn.fss.livebid.serveur.config.ParametresEncheres;
import tn.fss.livebid.serveur.domaine.Enchere;
import tn.fss.livebid.serveur.domaine.EtatEnchere;
import tn.fss.livebid.serveur.domaine.ResultatCloture;
import tn.fss.livebid.serveur.domaine.ResultatOffre;
import tn.fss.livebid.serveur.messagerie.PublicateurEvenements;

/**
 * Cœur métier du serveur : toutes les enchères et <b>toutes les sections critiques</b>.
 *
 * <h2>Modèle de concurrence</h2>
 * <ul>
 *   <li>Les appels RMI arrivent sur plusieurs threads en même temps, et la minuterie de
 *       clôture tourne sur son propre thread : cette classe est utilisée en parallèle.</li>
 *   <li>{@code encheres} est une {@link ConcurrentHashMap} : lecture, ajout et parcours sont
 *       sûrs sans verrou global (on n'y fait que des ajouts).</li>
 *   <li>Les identifiants viennent d'un {@link AtomicLong} : attribution atomique sans verrou.</li>
 *   <li>L'état de CHAQUE enchère est protégé par SON PROPRE verrou
 *       ({@code synchronized (enchere)}) : deux offres sur la même enchère passent l'une après
 *       l'autre, deux offres sur des enchères différentes passent en parallèle.</li>
 *   <li>On ne prend jamais deux verrous d'enchère à la fois : aucun interblocage possible.</li>
 *   <li>L'heure est lue <b>sous</b> le verrou ; aucun accès réseau sous le verrou (le
 *       publicateur ne fait que mettre en file).</li>
 * </ul>
 */
public final class GestionnaireEncheres {

    private static final int TITRE_MAX = 60;
    private static final int DESCRIPTION_MAX = 500;
    /** Le dinar tunisien a 3 décimales (millimes). */
    private static final int DECIMALES_MAX = 3;

    private final ConcurrentMap<Long, Enchere> encheres = new ConcurrentHashMap<>();
    private final AtomicLong prochainId = new AtomicLong();
    private final Clock horloge;
    private final ParametresEncheres parametres;
    private final PublicateurEvenements publicateur;

    /**
     * @param horloge     horloge du serveur ({@code Clock.systemUTC()} en production ; une
     *                    horloge manuelle dans les tests, pour tester l'anti-sniping sans attendre)
     * @param parametres  règles des enchères
     * @param publicateur destination des événements (JMS à partir de la phase 3)
     */
    public GestionnaireEncheres(Clock horloge, ParametresEncheres parametres, PublicateurEvenements publicateur) {
        this.horloge = Objects.requireNonNull(horloge, "horloge");
        this.parametres = Objects.requireNonNull(parametres, "parametres");
        this.publicateur = Objects.requireNonNull(publicateur, "publicateur");
    }

    /**
     * Crée et ouvre une enchère.
     *
     * @param vendeur pseudo du vendeur (déjà authentifié par la session)
     * @param demande données du formulaire, revalidées ici
     * @return l'état initial de l'enchère
     * @throws ValidationException si une donnée est invalide
     */
    public EtatEnchere creerEnchere(String vendeur, DemandeNouvelleEnchere demande) throws ValidationException {
        Objects.requireNonNull(vendeur, "vendeur");
        valider(demande);

        long id = prochainId.incrementAndGet();
        long maintenant = horloge.millis();
        Enchere enchere = new Enchere(id, demande.titre().strip(), demande.description(), vendeur,
                demande.prixDepart(), demande.pas(), demande.prixReserve(),
                maintenant, maintenant + Duration.ofSeconds(demande.dureeSecondes()).toMillis());

        // On prend le verrou AVANT de rendre l'enchère visible : aucune offre ne peut donc
        // être traitée (ni annoncée) avant l'annonce de la création.
        synchronized (enchere) {
            encheres.put(id, enchere);
            EtatEnchere etat = enchere.etat();
            publicateur.enchereCreee(etat);
            return etat;
        }
    }

    /** Toutes les enchères (ouvertes et closes), triées par identifiant. */
    public List<EtatEnchere> listerEncheres() {
        List<EtatEnchere> resultat = new ArrayList<>();
        for (Enchere enchere : encheres.values()) {
            synchronized (enchere) { // un seul verrou à la fois
                resultat.add(enchere.etat());
            }
        }
        resultat.sort(Comparator.comparingLong(EtatEnchere::id));
        return resultat;
    }

    /** État complet d'une enchère (avec l'historique des offres). */
    public EtatEnchere consulterEnchere(long idEnchere) throws EnchereIntrouvableException {
        Enchere enchere = trouver(idEnchere);
        synchronized (enchere) {
            return enchere.etat();
        }
    }

    /**
     * Place une offre et renvoie le résultat de CETTE offre (voir {@link #placerOffreAvecReponses}).
     *
     * @throws EnchereIntrouvableException si l'enchère n'existe pas
     * @throws OffreRefuseeException       si l'offre est refusée (rien n'a changé)
     */
    public ResultatOffre placerOffre(String encherisseur, long idEnchere, BigDecimal montant)
            throws EnchereIntrouvableException, OffreRefuseeException {
        return placerOffreAvecReponses(encherisseur, idEnchere, montant).getFirst();
    }

    /**
     * Place une offre : vérification + mise à jour + réponses des enchères automatiques +
     * annonces, en <b>une seule étape atomique</b>.
     *
     * @return l'offre demandée (en premier), puis les offres automatiques qu'elle a déclenchées
     * @throws EnchereIntrouvableException si l'enchère n'existe pas
     * @throws OffreRefuseeException       si l'offre est refusée (rien n'a changé)
     */
    public List<ResultatOffre> placerOffreAvecReponses(String encherisseur, long idEnchere, BigDecimal montant)
            throws EnchereIntrouvableException, OffreRefuseeException {
        Objects.requireNonNull(encherisseur, "encherisseur");
        verifierMontant(montant, "Montant invalide : nombre positif avec au plus 3 décimales.");
        Enchere enchere = trouver(idEnchere);

        synchronized (enchere) {                    // ── début de la section critique ──
            long maintenant = horloge.millis();      // heure lue SOUS le verrou
            List<ResultatOffre> resultats = enchere.appliquerOffre(encherisseur, montant, maintenant, parametres);
            annoncer(resultats); // mise en file seulement : ordre garanti
            return resultats;
        }                                            // ── fin : verrou rendu, même en cas d'exception ──
    }

    /**
     * Inscrit (ou relève) une enchère automatique, puis laisse les enchères automatiques
     * répondre — dans la même section critique que les offres manuelles.
     *
     * @return l'état de l'enchère après l'opération
     */
    public EtatEnchere definirEnchereAuto(String pseudo, long idEnchere, BigDecimal maximum)
            throws EnchereIntrouvableException, OffreRefuseeException {
        Objects.requireNonNull(pseudo, "pseudo");
        verifierMontant(maximum, "Maximum invalide : nombre positif avec au plus 3 décimales.");
        Enchere enchere = trouver(idEnchere);

        synchronized (enchere) {
            long maintenant = horloge.millis();
            List<ResultatOffre> resultats = enchere.definirEnchereAuto(pseudo, maximum, maintenant, parametres);
            annoncer(resultats);
            return enchere.etat();
        }
    }

    /**
     * Annonce les offres d'une même opération, dans l'ordre. Un meneur que son enchère
     * automatique remet aussitôt en tête n'a jamais vraiment perdu la tête : on ne lui envoie
     * donc pas « vous avez été surenchéri » (il serait faux, et inquiétant).
     */
    private void annoncer(List<ResultatOffre> resultats) {
        if (resultats.isEmpty()) {
            return;
        }
        String meneurFinal = resultats.getLast().encherisseur();
        for (ResultatOffre r : resultats) {
            publicateur.offrePlacee(meneurFinal.equals(r.ancienMeneur())
                    ? new ResultatOffre(r.apres(), r.encherisseur(), null, r.prolongee())
                    : r);
        }
    }

    /** Contrôle d'un montant seul : ne touche à aucun état partagé, donc hors verrou. */
    private static void verifierMontant(BigDecimal montant, String message) throws OffreRefuseeException {
        if (montant == null || montant.signum() <= 0 || decimales(montant) > DECIMALES_MAX) {
            throw new OffreRefuseeException(RaisonRefus.MONTANT_INVALIDE, null, message);
        }
    }

    /**
     * Clôt toutes les enchères dont l'échéance est passée. Appelée régulièrement par la
     * {@link MinuterieServeur}. Chaque enchère est examinée sous son propre verrou, avec
     * l'heure relue à ce moment-là : une offre et la clôture ne peuvent jamais se chevaucher.
     *
     * @return le nombre d'enchères closes par cet appel
     */
    public int cloturerEncheresExpirees() {
        int closes = 0;
        // Le parcours d'une ConcurrentHashMap tolère les ajouts simultanés
        for (Enchere enchere : encheres.values()) {
            synchronized (enchere) {
                Optional<ResultatCloture> resultat = enchere.cloturerSiExpiree(horloge.millis());
                if (resultat.isPresent()) {
                    publicateur.enchereCloturee(resultat.get());
                    closes++;
                }
            }
        }
        return closes;
    }

    // ------------------------------------------------------------------ outils privés

    private Enchere trouver(long idEnchere) throws EnchereIntrouvableException {
        Enchere enchere = encheres.get(idEnchere);
        if (enchere == null) {
            throw new EnchereIntrouvableException(idEnchere);
        }
        return enchere;
    }

    private void valider(DemandeNouvelleEnchere d) throws ValidationException {
        if (d == null) {
            throw new ValidationException("demande", "Formulaire manquant.");
        }
        if (d.titre() == null || d.titre().isBlank()) {
            throw new ValidationException("titre", "Le titre est obligatoire.");
        }
        if (d.titre().strip().length() > TITRE_MAX) {
            throw new ValidationException("titre", "Le titre dépasse " + TITRE_MAX + " caractères.");
        }
        if (d.description() != null && d.description().length() > DESCRIPTION_MAX) {
            throw new ValidationException("description",
                    "La description dépasse " + DESCRIPTION_MAX + " caractères.");
        }
        exigerMontantPositif("prixDepart", "Le prix de départ", d.prixDepart());
        exigerMontantPositif("pas", "Le pas d'enchère", d.pas());
        if (d.prixReserve() != null) {
            exigerMontantPositif("prixReserve", "Le prix de réserve", d.prixReserve());
            if (d.prixReserve().compareTo(d.prixDepart()) < 0) {
                throw new ValidationException("prixReserve",
                        "Le prix de réserve doit être supérieur ou égal au prix de départ.");
            }
        }
        Duration duree = Duration.ofSeconds(d.dureeSecondes());
        if (duree.compareTo(parametres.dureeMin()) < 0 || duree.compareTo(parametres.dureeMax()) > 0) {
            throw new ValidationException("dureeSecondes", "La durée doit être comprise entre "
                    + parametres.dureeMin().toSeconds() + " s et " + parametres.dureeMax().toHours() + " h.");
        }
    }

    private static void exigerMontantPositif(String champ, String libelle, BigDecimal valeur)
            throws ValidationException {
        if (valeur == null || valeur.signum() <= 0) {
            throw new ValidationException(champ, libelle + " doit être strictement positif.");
        }
        if (decimales(valeur) > DECIMALES_MAX) {
            throw new ValidationException(champ, libelle + " accepte au plus 3 décimales.");
        }
    }

    private static int decimales(BigDecimal valeur) {
        return Math.max(0, valeur.stripTrailingZeros().scale());
    }
}

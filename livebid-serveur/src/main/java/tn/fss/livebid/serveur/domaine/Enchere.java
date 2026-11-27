package tn.fss.livebid.serveur.domaine;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Collectors;

import tn.fss.livebid.commun.exception.OffreRefuseeException;
import tn.fss.livebid.commun.exception.RaisonRefus;
import tn.fss.livebid.serveur.config.ParametresEncheres;

/**
 * Une enchère et ses règles métier, y compris l'<b>enchère automatique</b>.
 *
 * <h2>Règle de concurrence (importante)</h2>
 * <p>Cette classe <b>n'est pas thread-safe à elle seule</b>. Son état est protégé par son
 * propre moniteur : toute méthode qui lit ou modifie l'état doit être appelée à l'intérieur
 * d'un bloc {@code synchronized (enchere)}. C'est {@code GestionnaireEncheres} qui pose ces
 * blocs, et c'est la seule classe qui manipule des {@code Enchere}.</p>
 *
 * <p>Pourquoi ne pas mettre {@code synchronized} sur chaque méthode ici ? Parce que
 * l'étape atomique doit englober « appliquer l'offre » <i>et</i> « mettre les événements en
 * file » (pour que les événements sortent dans l'ordre exact des offres). Ce périmètre est
 * décidé par {@code GestionnaireEncheres}. Les {@code assert Thread.holdsLock(this)}
 * vérifient cette règle pendant les tests (Maven active les assertions en test).</p>
 *
 * <h2>Enchère automatique</h2>
 * <p>Un utilisateur fixe un <b>maximum secret</b>. Chaque fois qu'il est dépassé, le serveur
 * enchérit pour lui du minimum nécessaire (prix + pas), sans dépasser son maximum. Quand deux
 * enchères automatiques s'affrontent, le plus haut maximum gagne, au maximum de l'autre + un
 * pas (plafonné à son propre maximum) ; à égalité, le premier inscrit gagne. Ces réponses
 * automatiques sont calculées <b>sous le même verrou</b> que l'offre qui les déclenche : elles
 * font partie de la même opération atomique.</p>
 */
public final class Enchere {

    private static final String VERROU_REQUIS = "verrou de l'enchère requis";

    /** Une enchère automatique inscrite : maximum secret et ordre d'inscription (départage). */
    private record EnchereAuto(String pseudo, BigDecimal maximum, long ordre) {
    }

    // ---- Données fixées à la création (final : jamais modifiées) ----
    private final long id;
    private final String titre;
    private final String description;
    private final String vendeur;
    private final BigDecimal prixDepart;
    private final BigDecimal pas;
    private final BigDecimal prixReserve; // null = pas de prix de réserve
    private final long creeLe;

    // ---- État modifiable, protégé par le moniteur de cet objet ----
    private long fin;
    private StatutEnchere statut = StatutEnchere.OUVERTE;
    private BigDecimal prixActuel; // null tant qu'il n'y a aucune offre
    private String meneur;         // null tant qu'il n'y a aucune offre
    private final List<Offre> offres = new ArrayList<>();
    private final Map<String, EnchereAuto> encheresAuto = new LinkedHashMap<>();
    private long compteurInscriptions;
    private int nombreProlongations;
    private long version = 1;

    public Enchere(long id, String titre, String description, String vendeur,
                   BigDecimal prixDepart, BigDecimal pas, BigDecimal prixReserve,
                   long creeLe, long fin) {
        this.id = id;
        this.titre = Objects.requireNonNull(titre, "titre");
        this.description = description == null ? "" : description;
        this.vendeur = Objects.requireNonNull(vendeur, "vendeur");
        this.prixDepart = Objects.requireNonNull(prixDepart, "prixDepart");
        this.pas = Objects.requireNonNull(pas, "pas");
        this.prixReserve = prixReserve;
        this.creeLe = creeLe;
        this.fin = fin;
    }

    /** Identifiant : immuable, donc lisible sans verrou. */
    public long getId() {
        return id;
    }

    /** Minimum de la prochaine offre. <b>À appeler sous le verrou de l'enchère.</b> */
    public BigDecimal minimumProchaineOffre() {
        assert Thread.holdsLock(this) : VERROU_REQUIS;
        return prixActuel == null ? prixDepart : prixActuel.add(pas);
    }

    /**
     * Vérifie puis applique une offre, puis les réponses des enchères automatiques.
     * <b>À appeler sous le verrou de l'enchère.</b>
     *
     * <p>Toutes les vérifications ont lieu <b>avant</b> la première modification : si
     * l'offre est refusée, l'enchère reste exactement dans son état précédent.</p>
     *
     * @param maintenant heure du serveur, lue <b>sous le verrou</b> par l'appelant
     * @return l'offre demandée (en premier), suivie des éventuelles offres automatiques
     * @throws OffreRefuseeException si l'offre est refusée (l'état n'a pas changé)
     */
    public List<ResultatOffre> appliquerOffre(String encherisseur, BigDecimal montant, long maintenant,
                                              ParametresEncheres parametres) throws OffreRefuseeException {
        assert Thread.holdsLock(this) : VERROU_REQUIS;

        // 1) Vérifications — aucune modification ici
        verifierOuverte(maintenant);
        if (encherisseur.equals(vendeur)) {
            throw new OffreRefuseeException(RaisonRefus.PROPRE_ENCHERE, null,
                    "Vous ne pouvez pas enchérir sur votre propre article.");
        }
        if (encherisseur.equals(meneur)) {
            throw new OffreRefuseeException(RaisonRefus.DEJA_MENEUR, null,
                    "Vous êtes déjà le meilleur enchérisseur.");
        }
        BigDecimal minimum = minimumProchaineOffre();
        if (montant.compareTo(minimum) < 0) { // compareTo et non equals : 120 et 120.00 sont égaux
            throw new OffreRefuseeException(RaisonRefus.MONTANT_TROP_BAS, minimum,
                    "Offre trop basse : le minimum est de " + minimum.toPlainString() + " TND.");
        }

        // 2) Modifications — l'offre est acceptée, puis les enchères automatiques répondent
        List<ResultatOffre> resultats = new ArrayList<>();
        resultats.add(enregistrer(encherisseur, montant, maintenant, parametres, false));
        repondreAutomatiquement(maintenant, parametres, resultats);
        return resultats;
    }

    /**
     * Inscrit (ou relève) l'enchère automatique d'un utilisateur, puis laisse les enchères
     * automatiques répondre. <b>À appeler sous le verrou de l'enchère.</b>
     *
     * @return les offres placées automatiquement (liste vide si l'utilisateur était déjà en tête)
     * @throws OffreRefuseeException enchère terminée, propre article, ou maximum trop bas
     */
    public List<ResultatOffre> definirEnchereAuto(String pseudo, BigDecimal maximum, long maintenant,
                                                  ParametresEncheres parametres) throws OffreRefuseeException {
        assert Thread.holdsLock(this) : VERROU_REQUIS;
        verifierOuverte(maintenant);
        if (pseudo.equals(vendeur)) {
            throw new OffreRefuseeException(RaisonRefus.PROPRE_ENCHERE, null,
                    "Vous ne pouvez pas enchérir sur votre propre article.");
        }
        // Déjà en tête : le maximum doit permettre de répondre à la prochaine offre adverse
        BigDecimal minimum = pseudo.equals(meneur) ? prixActuel.add(pas) : minimumProchaineOffre();
        if (maximum.compareTo(minimum) < 0) {
            throw new OffreRefuseeException(RaisonRefus.MONTANT_TROP_BAS, minimum,
                    "Maximum trop bas : il doit être d'au moins " + minimum.toPlainString() + " TND.");
        }
        encheresAuto.put(pseudo, new EnchereAuto(pseudo, maximum, ++compteurInscriptions));

        List<ResultatOffre> resultats = new ArrayList<>();
        repondreAutomatiquement(maintenant, parametres, resultats);
        return resultats;
    }

    /**
     * Fait jouer les enchères automatiques jusqu'à ce que plus personne ne puisse répondre.
     * Chaque tour élimine au moins un concurrent : la boucle se termine toujours.
     */
    private void repondreAutomatiquement(long maintenant, ParametresEncheres parametres, List<ResultatOffre> resultats) {
        for (int tour = 0; tour <= 2 * encheresAuto.size() + 1; tour++) {
            BigDecimal minimum = minimumProchaineOffre();
            Optional<EnchereAuto> challenger = encheresAuto.values().stream()
                    .filter(a -> !a.pseudo().equals(meneur) && a.maximum().compareTo(minimum) >= 0)
                    .min(Comparator.comparing(EnchereAuto::maximum).reversed()
                            .thenComparingLong(EnchereAuto::ordre));
            if (challenger.isEmpty()) {
                return; // personne ne peut (ou ne veut) surenchérir
            }
            EnchereAuto c = challenger.get();
            EnchereAuto defenseur = meneur == null ? null : encheresAuto.get(meneur);

            if (defenseur != null && defenseur.maximum().compareTo(minimum) >= 0) {
                // Duel entre deux enchères automatiques : réglé en une seule offre
                int comparaison = defenseur.maximum().compareTo(c.maximum());
                boolean defenseurGagne = comparaison > 0 || (comparaison == 0 && defenseur.ordre() < c.ordre());
                EnchereAuto gagnant = defenseurGagne ? defenseur : c;
                EnchereAuto perdant = defenseurGagne ? c : defenseur;
                BigDecimal prix = gagnant.maximum().min(perdant.maximum().add(pas));
                resultats.add(enregistrer(gagnant.pseudo(), prix, maintenant, parametres, true));
            } else {
                // Le meneur ne peut pas répondre : le challenger prend la tête au minimum
                resultats.add(enregistrer(c.pseudo(), minimum, maintenant, parametres, true));
            }
        }
    }

    /** Enregistre une offre déjà validée (manuelle ou automatique). */
    private ResultatOffre enregistrer(String encherisseur, BigDecimal montant, long maintenant,
                                      ParametresEncheres parametres, boolean automatique) {
        // Le meneur qui se « relève » lui-même (duel gagné) n'est pas « surenchéri »
        String ancienMeneur = encherisseur.equals(meneur) ? null : meneur;
        prixActuel = montant;
        meneur = encherisseur;
        offres.add(new Offre(encherisseur, montant, maintenant, automatique));
        version++;

        // Anti-sniping : une offre de dernière minute redonne du temps aux autres
        boolean prolongee = false;
        if (fin - maintenant < parametres.fenetreAntiSniping().toMillis()) {
            fin = maintenant + parametres.prolongation().toMillis();
            nombreProlongations++;
            prolongee = true;
        }
        return new ResultatOffre(etat(), encherisseur, ancienMeneur, prolongee);
    }

    private void verifierOuverte(long maintenant) throws OffreRefuseeException {
        if (statut != StatutEnchere.OUVERTE || maintenant >= fin) {
            throw new OffreRefuseeException(RaisonRefus.ENCHERE_TERMINEE, null, "L'enchère est terminée.");
        }
    }

    /**
     * Clôt l'enchère si elle est encore ouverte et que son échéance est passée.
     * <b>À appeler sous le verrou de l'enchère.</b>
     *
     * @param maintenant heure du serveur, lue sous le verrou par l'appelant
     * @return le résultat de la clôture, ou vide si l'enchère ne devait pas (encore) être close
     */
    public Optional<ResultatCloture> cloturerSiExpiree(long maintenant) {
        assert Thread.holdsLock(this) : VERROU_REQUIS;
        if (statut != StatutEnchere.OUVERTE || maintenant < fin) {
            return Optional.empty();
        }
        statut = StatutEnchere.CLOTUREE;
        version++;
        EtatEnchere apres = etat();
        boolean vendue = meneur != null && apres.reserveAtteinte();
        return Optional.of(new ResultatCloture(apres, vendue, vendue ? meneur : null, prixActuel));
    }

    /** Copie cohérente et immuable de l'état. <b>À appeler sous le verrou de l'enchère.</b> */
    public EtatEnchere etat() {
        assert Thread.holdsLock(this) : VERROU_REQUIS;
        Map<String, BigDecimal> maxima = encheresAuto.values().stream()
                .collect(Collectors.toUnmodifiableMap(EnchereAuto::pseudo, EnchereAuto::maximum));
        return new EtatEnchere(id, titre, description, vendeur, prixDepart, pas, prixReserve,
                prixActuel, meneur, List.copyOf(offres), creeLe, fin, statut, nombreProlongations,
                version, maxima);
    }
}

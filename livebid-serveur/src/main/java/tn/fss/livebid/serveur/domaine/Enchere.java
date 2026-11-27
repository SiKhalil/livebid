package tn.fss.livebid.serveur.domaine;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

import tn.fss.livebid.commun.exception.OffreRefuseeException;
import tn.fss.livebid.commun.exception.RaisonRefus;
import tn.fss.livebid.serveur.config.ParametresEncheres;

/**
 * Une enchère et ses règles métier.
 *
 * <h2>Règle de concurrence (importante)</h2>
 * <p>Cette classe <b>n'est pas thread-safe à elle seule</b>. Son état est protégé par son
 * propre moniteur : toute méthode qui lit ou modifie l'état doit être appelée à l'intérieur
 * d'un bloc {@code synchronized (enchere)}. C'est {@code GestionnaireEncheres} qui pose ces
 * blocs, et c'est la seule classe qui manipule des {@code Enchere}.</p>
 *
 * <p>Pourquoi ne pas mettre {@code synchronized} sur chaque méthode ici ? Parce que
 * l'étape atomique doit englober « appliquer l'offre » <i>et</i> « mettre l'événement en
 * file » (pour que les événements sortent dans l'ordre exact des offres). Ce périmètre est
 * décidé par {@code GestionnaireEncheres}. Les {@code assert Thread.holdsLock(this)}
 * vérifient cette règle pendant les tests (Maven active les assertions en test).</p>
 */
public final class Enchere {

    private static final String VERROU_REQUIS = "verrou de l'enchère requis";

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
     * Vérifie puis applique une offre. <b>À appeler sous le verrou de l'enchère.</b>
     *
     * <p>Toutes les vérifications ont lieu <b>avant</b> la première modification : si
     * l'offre est refusée, l'enchère reste exactement dans son état précédent.</p>
     *
     * @param encherisseur pseudo de l'enchérisseur
     * @param montant      montant proposé (déjà contrôlé : positif, 3 décimales max.)
     * @param maintenant   heure du serveur, lue <b>sous le verrou</b> par l'appelant
     * @param parametres   règles anti-sniping
     * @return le résultat de l'offre acceptée
     * @throws OffreRefuseeException si l'offre est refusée (l'état n'a pas changé)
     */
    public ResultatOffre appliquerOffre(String encherisseur, BigDecimal montant, long maintenant,
                                        ParametresEncheres parametres) throws OffreRefuseeException {
        assert Thread.holdsLock(this) : VERROU_REQUIS;

        // 1) Vérifications — aucune modification ici
        if (statut != StatutEnchere.OUVERTE || maintenant >= fin) {
            throw new OffreRefuseeException(RaisonRefus.ENCHERE_TERMINEE, null,
                    "L'enchère est terminée.");
        }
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

        // 2) Modifications — l'offre est acceptée
        String ancienMeneur = meneur;
        prixActuel = montant;
        meneur = encherisseur;
        offres.add(new Offre(encherisseur, montant, maintenant));
        version++;

        // 3) Anti-sniping : une offre de dernière minute redonne du temps aux autres
        boolean prolongee = false;
        if (fin - maintenant < parametres.fenetreAntiSniping().toMillis()) {
            fin = maintenant + parametres.prolongation().toMillis();
            nombreProlongations++;
            prolongee = true;
        }
        return new ResultatOffre(etat(), encherisseur, ancienMeneur, prolongee);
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
        return new EtatEnchere(id, titre, description, vendeur, prixDepart, pas, prixReserve,
                prixActuel, meneur, List.copyOf(offres), creeLe, fin, statut, nombreProlongations,
                version);
    }
}

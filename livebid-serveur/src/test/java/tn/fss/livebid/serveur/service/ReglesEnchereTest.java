package tn.fss.livebid.serveur.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import tn.fss.livebid.commun.dto.DemandeNouvelleEnchere;
import tn.fss.livebid.commun.exception.EnchereIntrouvableException;
import tn.fss.livebid.commun.exception.OffreRefuseeException;
import tn.fss.livebid.commun.exception.RaisonRefus;
import tn.fss.livebid.commun.exception.ValidationException;
import tn.fss.livebid.serveur.config.ParametresEncheres;
import tn.fss.livebid.serveur.domaine.EtatEnchere;
import tn.fss.livebid.serveur.domaine.ResultatOffre;
import tn.fss.livebid.serveur.support.HorlogeManuelle;
import tn.fss.livebid.serveur.support.PublicateurEnregistreur;

/** Règles d'une offre et validation du formulaire de création. */
class ReglesEnchereTest {

    private PublicateurEnregistreur publicateur;
    private GestionnaireEncheres gestionnaire;
    private long idEnchere;

    @BeforeEach
    void preparer() throws Exception {
        publicateur = new PublicateurEnregistreur();
        gestionnaire = new GestionnaireEncheres(new HorlogeManuelle(1_000_000), ParametresEncheres.parDefaut(),
                publicateur);
        idEnchere = gestionnaire.creerEnchere("alice", demande("100", "5", null, 60)).id();
    }

    static DemandeNouvelleEnchere demande(String depart, String pas, String reserve, long secondes) {
        return new DemandeNouvelleEnchere("Appareil photo vintage", "Bon état", new BigDecimal(depart),
                new BigDecimal(pas), reserve == null ? null : new BigDecimal(reserve), secondes);
    }

    private static BigDecimal tnd(String valeur) {
        return new BigDecimal(valeur);
    }

    @Test
    @DisplayName("La première offre peut être égale au prix de départ")
    void premiereOffreAuPrixDeDepart() throws Exception {
        ResultatOffre r = gestionnaire.placerOffre("bob", idEnchere, tnd("100"));
        assertEquals(0, tnd("100").compareTo(r.apres().prixActuel()));
        assertEquals("bob", r.apres().meneur());
        assertNull(r.ancienMeneur());
        assertEquals(2, r.apres().version()); // 1 à la création, +1 par offre
    }

    @Test
    @DisplayName("Une première offre sous le prix de départ est refusée (minimum 100)")
    void premiereOffreTropBasse() {
        OffreRefuseeException e = assertThrows(OffreRefuseeException.class,
                () -> gestionnaire.placerOffre("bob", idEnchere, tnd("99.999")));
        assertEquals(RaisonRefus.MONTANT_TROP_BAS, e.getRaison());
        assertEquals(0, tnd("100").compareTo(e.getMinimumProchaineOffre()));
    }

    @Test
    @DisplayName("Les offres suivantes doivent dépasser le prix actuel d'au moins un pas")
    void offreSuivanteAvecPas() throws Exception {
        gestionnaire.placerOffre("bob", idEnchere, tnd("100"));
        OffreRefuseeException e = assertThrows(OffreRefuseeException.class,
                () -> gestionnaire.placerOffre("carol", idEnchere, tnd("104")));
        assertEquals(RaisonRefus.MONTANT_TROP_BAS, e.getRaison());
        assertEquals(0, tnd("105").compareTo(e.getMinimumProchaineOffre()));

        ResultatOffre ok = gestionnaire.placerOffre("carol", idEnchere, tnd("105.000"));
        assertEquals("bob", ok.ancienMeneur()); // bob devra être prévenu qu'il est surenchéri
    }

    @Test
    @DisplayName("Le vendeur ne peut pas enchérir sur son propre article")
    void vendeurInterdit() {
        OffreRefuseeException e = assertThrows(OffreRefuseeException.class,
                () -> gestionnaire.placerOffre("alice", idEnchere, tnd("200")));
        assertEquals(RaisonRefus.PROPRE_ENCHERE, e.getRaison());
    }

    @Test
    @DisplayName("Le meilleur enchérisseur ne peut pas se surenchérir lui-même")
    void meneurNePeutPasSurenchérir() throws Exception {
        gestionnaire.placerOffre("bob", idEnchere, tnd("100"));
        OffreRefuseeException e = assertThrows(OffreRefuseeException.class,
                () -> gestionnaire.placerOffre("bob", idEnchere, tnd("150")));
        assertEquals(RaisonRefus.DEJA_MENEUR, e.getRaison());
    }

    @Test
    @DisplayName("Montants invalides : négatif, nul, absent ou plus de 3 décimales")
    void montantsInvalides() {
        for (BigDecimal montant : new BigDecimal[] {tnd("-5"), tnd("0"), null, tnd("120.1234")}) {
            OffreRefuseeException e = assertThrows(OffreRefuseeException.class,
                    () -> gestionnaire.placerOffre("bob", idEnchere, montant));
            assertEquals(RaisonRefus.MONTANT_INVALIDE, e.getRaison());
        }
    }

    @Test
    @DisplayName("Un refus ne modifie rien et ne publie aucun événement")
    void refusSansEffet() throws Exception {
        gestionnaire.placerOffre("bob", idEnchere, tnd("100"));
        EtatEnchere avant = gestionnaire.consulterEnchere(idEnchere);
        int evenementsAvant = publicateur.evenements().size();

        assertThrows(OffreRefuseeException.class, () -> gestionnaire.placerOffre("carol", idEnchere, tnd("101")));

        assertEquals(avant, gestionnaire.consulterEnchere(idEnchere));
        assertEquals(evenementsAvant, publicateur.evenements().size());
    }

    @Test
    @DisplayName("Enchère inconnue → EnchereIntrouvableException")
    void enchereInconnue() {
        assertThrows(EnchereIntrouvableException.class, () -> gestionnaire.placerOffre("bob", 999, tnd("100")));
        assertThrows(EnchereIntrouvableException.class, () -> gestionnaire.consulterEnchere(999));
    }

    @Test
    @DisplayName("Le formulaire de création est revalidé par le serveur")
    void creationValidee() {
        List<DemandeNouvelleEnchere> invalides = List.of(
                new DemandeNouvelleEnchere("  ", "", tnd("10"), tnd("1"), null, 60),           // titre vide
                new DemandeNouvelleEnchere("x".repeat(61), "", tnd("10"), tnd("1"), null, 60), // titre trop long
                demande("0", "1", null, 60),                                                  // prix nul
                demande("10", "-1", null, 60),                                                // pas négatif
                demande("10", "1", "5", 60),                                                  // réserve < départ
                demande("10.0001", "1", null, 60),                                            // 4 décimales
                demande("10", "1", null, 5),                                                  // trop courte
                demande("10", "1", null, 90_000));                                            // trop longue
        for (DemandeNouvelleEnchere d : invalides) {
            assertThrows(ValidationException.class, () -> gestionnaire.creerEnchere("alice", d), d.toString());
        }
    }

    @Test
    @DisplayName("La création publie ENCHERE_CREEE et l'enchère apparaît dans la liste")
    void creationPublieeEtListee() {
        assertEquals("CREEE", publicateur.evenements().getFirst().type());
        List<EtatEnchere> toutes = gestionnaire.listerEncheres();
        assertEquals(1, toutes.size());
        assertTrue(toutes.getFirst().offres().isEmpty());
        assertEquals(1_000_000 + 60_000, toutes.getFirst().fin());
    }
}

package tn.fss.livebid.serveur.messagerie;

import tn.fss.livebid.serveur.domaine.EtatEnchere;
import tn.fss.livebid.serveur.domaine.ResultatCloture;
import tn.fss.livebid.serveur.domaine.ResultatOffre;

/**
 * Ce que le serveur annonce au monde extérieur à chaque changement d'état.
 *
 * <p>{@code GestionnaireEncheres} ne connaît que cette interface, jamais JMS : on peut donc
 * tester les règles et les verrous sans broker. L'implémentation JMS (phase 3) traduira ces
 * appels en messages sur le Topic public et sur les Queues privées (surenchéri, gagné, vendu).</p>
 *
 * <h2>Contrat</h2>
 * <p>Ces méthodes sont appelées <b>sous le verrou d'une enchère</b>. Elles doivent donc être
 * rapides et <b>non bloquantes</b> : simple mise en file, aucun accès réseau. Comme la mise
 * en file a lieu sous le verrou, l'ordre des événements est exactement l'ordre dans lequel
 * les changements ont été appliqués.</p>
 */
public interface PublicateurEvenements {

    /** Une nouvelle enchère vient d'être ouverte. */
    void enchereCreee(EtatEnchere enchere);

    /** Une offre vient d'être acceptée (peut-être avec prolongation anti-sniping). */
    void offrePlacee(ResultatOffre resultat);

    /** Une enchère vient d'être close. */
    void enchereCloturee(ResultatCloture resultat);

    /** Publicateur qui n'annonce rien (avant la phase 3, ou dans certains tests). */
    PublicateurEvenements AUCUN = new PublicateurEvenements() {
        @Override
        public void enchereCreee(EtatEnchere enchere) {
        }

        @Override
        public void offrePlacee(ResultatOffre resultat) {
        }

        @Override
        public void enchereCloturee(ResultatCloture resultat) {
        }
    };
}

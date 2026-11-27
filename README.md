# LiveBid — Plateforme d'enchères en temps réel répartie

> Mini-projet **Développement d'applications réparties** — LSI3, Faculté des Sciences de Sfax, 2026–2027
> Technologies réparties : **RMI · JMS (ActiveMQ) · JNDI** — Interface : **JavaFX**

🚧 *Projet en cours de développement — ce README est complété au fil des phases.*

## Le projet

Plusieurs utilisateurs, chacun avec son client JavaFX, créent des enchères chronométrées et enchérissent en direct. Le serveur valide chaque offre de façon atomique ; les prix, prolongations et notifications (« vous avez été surenchéri », « vous avez gagné ») arrivent instantanément chez tous les clients concernés.

Points forts : validation concurrente sûre, **anti-sniping** (une offre de dernière seconde prolonge l'enchère), **enchère automatique** (un maximum secret : le serveur enchérit pour vous), **prix de réserve**, **notifications livrées même après une déconnexion**.

### Enchère automatique

Vous fixez un **maximum secret**. Chaque fois que quelqu'un vous dépasse, le serveur enchérit aussitôt pour vous du minimum nécessaire (prix + pas), sans jamais dépasser votre maximum. Si deux enchères automatiques s'affrontent, le plus haut maximum gagne, au maximum de l'autre + un pas ; à égalité, le premier inscrit garde la tête. Le calcul a lieu sur le serveur, **dans la même opération atomique** que l'offre qui le déclenche.

## Aperçu

| Enchère en direct, alerte « surenchéri » | Anti-sniping : l'enchère est prolongée |
|---|---|
| ![Surenchéri et alertes](docs/captures/surencheri-alertes.png) | ![Anti-sniping](docs/captures/anti-sniping.png) |
| **Enchère automatique : duel gagné** | **Clôture : article vendu** |
| ![Enchère automatique](docs/captures/enchere-automatique.png) | ![Enchère vendue](docs/captures/enchere-vendue.png) |

## Rôle de chaque technologie

| Technologie | Rôle dans LiveBid |
|---|---|
| **RMI** | Commandes synchrones client → serveur : connexion, création, consultation, **enchère** (réponse ou refus immédiat) |
| **JMS — Topic** | Diffusion asynchrone à tous les clients : nouvelle enchère, nouveau prix, prolongation, clôture |
| **JMS — Queue** | Notifications privées et persistantes par utilisateur : surenchéri, gagné, vendu |
| **JNDI** | Recherche par nom de la ConnectionFactory, du Topic et des Queues (`jndi.properties`) |

Détails complets : [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md).

## Prérequis

- **JDK 25** (JDK ≥ 17 pour ActiveMQ 6, ≥ 23 pour JavaFX 25)
- **Apache ActiveMQ Classic 6.3.3** — <https://activemq.apache.org/components/classic/download>
- Maven n'est **pas** nécessaire : le projet fournit le wrapper `mvnw`

## Compilation et tests

```powershell
.\mvnw.cmd clean install
```

## Lancement

Chaque composant tourne dans **son propre processus** (un terminal chacun), depuis la racine du projet :

| Ordre | Composant | Commande |
|---|---|---|
| 1 | Broker JMS ActiveMQ (port 61616, console web http://127.0.0.1:8161) | dans le dossier d'ActiveMQ : `bin\activemq start` |
| 2 | Serveur (registre RMI, port 1099) | `.\serveur.cmd` |
| 3 | **Client JavaFX** (autant que voulu, un par utilisateur) | `.\client.cmd` — ou, dans IntelliJ, la classe `LanceurClient` |
| 3 | Client texte de test (facultatif) | `.\client-console.cmd` puis `aide` |

Dans le client JavaFX : se connecter avec un pseudo, créer une enchère avec « + Nouvelle enchère », la sélectionner dans le marché et enchérir. Ouvrir plusieurs clients (pseudos différents) pour voir les prix, les prolongations et les alertes arriver en direct.

Exemple avec le client texte : `connecter alice`, `creer 100 5 120 Vélo de route`, puis dans un autre terminal `connecter bob`, `offrir 1 100`, `voir 1`, `auto 1 300` (enchère automatique jusqu'à 300 TND). Les lignes `⚡ [direct]` (Topic) et `⚡ [pour vous]` (Queue privée) arrivent toutes seules par JMS.

Le serveur démarre même si le broker n'est pas lancé : les enchères fonctionnent via RMI, et les événements partent dès que le broker est disponible. Pour se passer complètement de JMS : `.\serveur.cmd -Dlivebid.jms=false`.

**Démo sur deux machines :** lancer le serveur avec l'adresse IP de sa machine sur le réseau local, puis donner cette adresse aux clients :

```powershell
.\serveur.cmd -Djava.rmi.server.hostname=192.168.1.10
```
```powershell
.\client-console.cmd 192.168.1.10
```

(Autoriser les ports 1099 et 1100 dans le pare-feu Windows de la machine serveur.)

## Tolérance aux pannes

| Panne | Comportement |
|---|---|
| Broker JMS arrêté | Les enchères continuent via RMI ; voyant JMS rouge ; reconnexion automatique puis resynchronisation |
| Broker absent à la connexion d'un client | Nouvel essai d'abonnement toutes les 10 s, sans intervention |
| Serveur arrêté | Détecté par le signe de vie (≤ 10 s) : voyant RMI rouge, bouton « Enchérir » désactivé ; reprise automatique à son retour |
| Serveur redémarré (état perdu) | Retour à l'écran de connexion avec un message clair |
| Client fermé brutalement | Sa session expire après 30 s ; ses notifications l'attendent dans sa Queue persistante |
| Serveur bloqué (ne répond plus) | Chaque appel abandonne après 15 s ; la fermeture de l'application rend la main en 3 s |

**Charge mesurée** : 50 clients × 100 offres = 5000 offres en 1,8 s, aucune erreur, et chaque observateur JMS reçoit tous les événements dans l'ordre (détails dans `docs/TESTING.md`).

Détail des tests (automatiques et réels) : [docs/TESTING.md](docs/TESTING.md).

## Structure du dépôt

| Module | Contenu |
|---|---|
| `livebid-commun` | Contrat partagé : interface RMI `ServiceEncheres`, DTO, exceptions, événements JMS, `jndi.properties`, `LocalisateurJndi`, `CodecMessages` |
| `livebid-serveur` | Serveur : registre RMI, sessions, règles et verrous des enchères, clôture planifiée, `PublicateurJms` |
| `livebid-client` | Client : `PasserelleRmi`, `AbonneEvenements` (JMS), `ServicesClient` (appels hors thread JavaFX), état observable, écrans JavaFX, client texte de test |

## Avancement

| Phase | État |
|---|---|
| 0 — Mise en place | ✅ |
| 1 — Règles d'enchère et verrous | ✅ |
| 2 — RMI (contrat, serveur, sessions, client texte) | ✅ |
| 3 — JMS + JNDI (Topic public, Queues privées, publication sur thread dédié) | ✅ |
| 4 — Interface JavaFX (connexion, marché, détail, création, alertes) | ✅ |
| 5 — Robustesse : détection des pannes, reprises automatiques, messages clairs | ✅ |
| 6 — Enchère automatique (maximum secret, duels, sous le même verrou) | ✅ |
| 7 — Campagne de tests (charge, mode réseau, délais de garde) | ✅ — reste : test sur deux PC et test manuel de l'IHM |
| 8 — Vidéo | à venir |

## Équipe

| Membre | Contribution |
|---|---|
| Fattoum Mohamed Khalil | *à compléter honnêtement* |
| Sammoudi Ameni | *à compléter honnêtement* |

Groupe LSI3 1.2.

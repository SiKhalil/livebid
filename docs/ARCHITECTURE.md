# LiveBid — Dossier d'architecture

> Plateforme d'enchères en temps réel répartie — **RMI · JMS · JNDI** — Mini-projet *Développement d'applications réparties*, LSI3, Faculté des Sciences de Sfax (2026–2027).

## 1. Présentation

LiveBid est une salle des ventes répartie : plusieurs utilisateurs, chacun sur sa propre machine avec un client JavaFX, créent des enchères chronométrées et enchérissent en direct.

- Les **commandes** (connexion, création, enchère) sont des appels **RMI synchrones** vers un serveur central, qui valide chaque offre de façon **atomique** : deux offres quasi simultanées ne peuvent jamais corrompre une enchère.
- Les **changements d'état** sont poussés de façon **asynchrone** par un broker **ActiveMQ** : un **Topic JMS** diffuse les mises à jour publiques à tous les clients, et une **Queue JMS privée et persistante** par utilisateur transporte les notifications « surenchéri / gagné / vendu », même si l'utilisateur est hors ligne.
- Les clients trouvent les ressources du broker par leur nom grâce à **JNDI**.
- Fonctionnalités au-delà d'une enchère classique : **anti-sniping** (une offre de dernière seconde prolonge l'enchère), **prix de réserve**, et, si le temps le permet, **enchère automatique (proxy bidding)**.

## 2. Choix des fonctionnalités

| Fonctionnalité | Difficulté | Apport pédagogique | Impact sur la grille | Difficulté à l'oral | Décision |
|---|---|---|---|---|---|
| Connexion par pseudo (sans mot de passe) + jeton de session | Faible | Moyen | RMI | Faible | ✅ Cœur |
| Expiration de session après 30 s sans « battement de cœur » | Faible | Élevé : détecter un client tombé sans connexion permanente | Qualité technique | Faible | ✅ Cœur |
| Créer / lister / consulter une enchère | Faible | Moyen | RMI + IHM | Faible | ✅ Cœur |
| **Enchérir avec validation atomique** | Moyenne | **Très élevé** | Technologies (10) + qualité technique (2) | Moyenne | ✅ Cœur |
| Mises à jour en direct (Topic) | Faible | Élevé : publish/subscribe | JMS (5) | Faible | ✅ Cœur |
| Notifications privées (Queue) : surenchéri, gagné, vendu | Faible | Élevé : Topic vs Queue | JMS (5) | Faible | ✅ Cœur |
| Notifications reçues après une déconnexion | Gratuit (Queue persistante) | Élevé | JMS + démo | Faible | ✅ Cœur |
| Clôture chronométrée + désignation du gagnant | Moyenne | Élevé : course minuterie / dernière offre | Qualité technique, originalité | Moyenne | ✅ Cœur |
| **Anti-sniping** | Faible | Élevé | Originalité du sujet | Faible | ✅ Cœur |
| Compte à rebours côté client | Faible | Moyen : horloges différentes | IHM, vidéo | Faible | ✅ Cœur |
| Prix de réserve | Faible | Faible | Sujet | Faible | ✅ Petit |
| Tests automatiques de concurrence | Faible-moyenne | **Très élevé : une preuve, pas une affirmation** | Qualité technique, entretien | Faible | ✅ Cœur |
| Reprise après panne du broker / serveur | Moyenne | Élevé | Qualité technique, entretien | Moyenne | ✅ Phase 5 |
| Enchère automatique (proxy) | Moyenne | Élevé | Sujet 2 → 3 | Moyenne | ✅ Phase 6 |
| Graphique des prix, filtres | Faible | Faible | IHM, vidéo | Faible | 🟡 Si le temps le permet |
| Docker (broker) | Faible | Moyen | Distinction (partielle) | Moyenne | 🟡 Tout à la fin |
| Base de données | Moyenne-élevée | Moyen | Rapproche d'une appli de « gestion » (1/3) | Moyenne | ❌ État en mémoire, limite documentée |
| Mots de passe, SSL, CORBA | Élevée | Variable | Distinction | Élevée | ❌ Hors délai |
| Callbacks RMI pour les notifications | Moyenne | Moyen | Doublon de JMS | Difficile : « pourquoi les deux ? » | ❌ |

## 3. Architecture du système

Il n'y a **pas d'application « vendeur » séparée** : comme sur une vraie place de marché, tout utilisateur peut vendre et enchérir ; le serveur interdit simplement d'enchérir sur sa propre enchère.

```mermaid
flowchart LR
    subgraph Clients["Clients JavaFX (×N, une machine chacun)"]
        C1[Client LiveBid]
    end
    subgraph Serveur["Serveur LiveBid (1 JVM)"]
        REG[Registre RMI :1099]
        SVC[ServiceEncheresImpl<br/>adaptateur RMI]
        MGR[GestionnaireEncheres<br/>règles + verrous]
        SES[GestionnaireSessions]
        CLO[MinuterieServeur<br/>toutes les 500 ms]
        PUB[PublicateurJms<br/>1 thread dédié]
    end
    subgraph Broker["ActiveMQ Classic 6.3.3 :61616"]
        T[(Topic<br/>livebid.encheres.evenements)]
        Q[(Queues<br/>livebid.utilisateur.&lt;pseudo&gt;)]
    end
    C1 -- "RMI (synchrone) : connecter, créer, lister, enchérir" --> SVC
    C1 -. lookup .-> REG
    SVC --> MGR
    SVC --> SES
    CLO --> MGR
    MGR -- "mise en file (non bloquante)" --> PUB
    PUB -- "JMS publish" --> T
    PUB -- "JMS send (persistant)" --> Q
    T -- "JMS (asynchrone)" --> C1
    Q -- "JMS (asynchrone)" --> C1
```

*JNDI : le serveur et les clients obtiennent la ConnectionFactory, le Topic et les Queues par leur nom, via `jndi.properties`.*

| Composant | Où | Responsabilité |
|---|---|---|
| **Client** (JavaFX, ×N) | Machine de chaque utilisateur | Connexion, consultation, création, enchères, notifications. Ne détient aucun état officiel |
| **Registre RMI** | Dans la JVM du serveur, port 1099 | Associe le nom `LiveBidService` à l'objet distant. Utilisé une fois pour trouver le serveur |
| **ServiceEncheresImpl** | Serveur | Point d'entrée RMI : vérifie le jeton, convertit en DTO, délègue. Aucune règle métier |
| **GestionnaireEncheres** | Serveur | Toutes les règles d'enchère et **tous** les verrous. N'importe ni RMI ni JMS |
| **GestionnaireSessions** | Serveur | Pseudo unique, battements de cœur, expiration |
| **MinuterieServeur** | Serveur, 1 thread planifié | Ferme les enchères expirées (500 ms), expire les sessions inactives (5 s) |
| **PublicateurJms** | Serveur, 1 thread dédié | Le seul code serveur qui parle au broker |
| **Broker ActiveMQ** | Processus séparé, port 61616 | Achemine les messages, stocke les messages persistants |
| **Topic** `livebid.encheres.evenements` | Broker | Événements publics pour tous, non persistants |
| **Queues** `livebid.utilisateur.<pseudo>` | Broker | Notifications privées, persistantes |
| **JNDI** | `jndi.properties` + `InitialContext` | Recherche des ressources JMS par nom logique |
| **Persistance** | — | Aucune côté serveur (enchères en mémoire, perdues au redémarrage — limite assumée). Le broker stocke lui-même les messages persistants (KahaDB) |

### Canaux de communication

| Canal | Technologie | Sens | Contenu | Pourquoi |
|---|---|---|---|---|
| `ServiceEncheres` | RMI | client → serveur, requête/réponse | connecter, signalerPresence, deconnecter, creerEnchere, listerEncheres, consulterEnchere, placerOffre | L'appelant a besoin d'une réponse ou d'une erreur typée, immédiatement |
| `livebid.encheres.evenements` | Topic JMS, non persistant | serveur → tous | ENCHERE_CREEE, OFFRE_PLACEE (avec nouvelle fin + indicateur `prolongee`), ENCHERE_CLOTUREE | Un message atteint tout le monde ; un ancien prix ne vaut rien, inutile de le stocker |
| `livebid.utilisateur.<pseudo>` | Queue JMS, **persistante** | serveur → un utilisateur | SURENCHERI, ENCHERE_GAGNEE, ENCHERE_VENDUE, ENCHERE_INVENDUE | Privé, ne doit pas être perdu, attend le retour de l'utilisateur |

### Décisions à retenir

- **Un seul Topic** (et non un par enchère) : la liste du marché a besoin de tous les événements ; un abonnement par client, tri par `idEnchere`.
- **Les événements portent l'état complet + un numéro de `version`.** Le client ignore tout événement qui n'est pas plus récent que ce qu'il a déjà.
- **Format : `MapMessage`** (clé/valeur typées), avec `typeEvenement` et `idEnchere` en propriétés JMS.
  - Pas `ObjectMessage` : ActiveMQ refuse de désérialiser les classes de paquets non déclarés « de confiance », et cela lierait chaque client à nos classes Java.
  - Pas de JSON : il faudrait une bibliothèque de plus.
- **RMI via le Registre directement, JNDI pour JMS.** La grille cite explicitement le Registre pour RMI ; passer aussi RMI par JNDI ajouterait un second fournisseur JNDI sans rien apporter (alternative citable à l'oral).

## 4. Flux de communication

**0. Connexion.** RMI `connecter` → le serveur réserve le pseudo de façon atomique et renvoie le jeton + l'heure serveur (le client calcule le décalage d'horloge) → recherches JNDI → connexion JMS, abonnement au Topic et à sa Queue (les notifications reçues hors ligne arrivent maintenant) → RMI `listerEncheres` → battement de cœur RMI toutes les 10 s. *On s'abonne d'abord et on charge ensuite, pour ne rater aucun événement entre les deux.*

**1. Créer une enchère.** Contrôle du formulaire côté client → tâche en arrière-plan → RMI `creerEnchere` → le serveur revalide (on ne fait jamais confiance au client) → `GestionnaireEncheres` attribue un id, fixe `fin = maintenant + durée` → ENCHERE_CREEE mis en file → retour de l'id → tous les clients reçoivent l'événement sur le Topic. *RMI : le vendeur attend l'id ou l'erreur. Topic : les autres doivent voir l'enchère sans interroger le serveur.*

**2. Lister.** RMI `listerEncheres` copie l'état de chaque enchère sous son verrou (un verrou à la fois) → ensuite, la liste reste à jour grâce au Topic, sans sondage.

**3. Consulter une enchère.** RMI `consulterEnchere(id)` → détails + historique + version + heure serveur. Les événements dont la version n'est pas plus récente sont ignorés.

**4. Enchérir.** Contrôle du montant → bouton désactivé pendant l'envoi → RMI `placerOffre(jeton, id, montant)` → verrou de l'enchère, vérifications, mise à jour, événements mis en file → reçu → « Vous êtes le meilleur enchérisseur ». *RMI : l'utilisateur doit savoir tout de suite si son offre est acceptée, et la décision doit être prise en un seul endroit.*

**5. Deux offres presque simultanées.** Prix 100, pas 5. Alice et Bob envoient 105. RMI traite les deux appels sur **deux threads**, qui tentent de prendre le même verrou :
- Alice l'obtient : offre acceptée (prix 105, version 8).
- Bob l'obtient ensuite : il est comparé au **nouvel** état ; 105 < 110 → `OffreRefuseeException(MONTANT_TROP_BAS, minimum = 110)`.

Si Bob avait offert 120, les deux offres seraient acceptées l'une après l'autre. Quel que soit l'ordre, l'état final est cohérent : **c'est le verrou qui fixe l'ordre, pas les horloges des clients.**

**6. Offre acceptée.** Sous le verrou : prix, meilleur enchérisseur, historique, version+1, prolongation éventuelle → OFFRE_PLACEE (Topic) et SURENCHERI pour l'ancien meneur (sa Queue) mis en file → reçu renvoyé.

**7. Offre refusée.** Toutes les vérifications ont lieu **avant toute modification** : un refus ne change rien et n'émet aucun événement. `OffreRefuseeException(raison, minimum)` est déclarée dans l'interface distante, RMI la renvoie au client. Une `RemoteException`, elle, signifie une panne réseau.

**8. Notification « surenchéri ».** SURENCHERI → Queue persistante `livebid.utilisateur.bob`. En ligne : notification immédiate avec « Enchérir 125 » en un clic. Hors ligne : le broker la garde jusqu'à la prochaine connexion.

**9. Mise à jour du prix en direct.** OFFRE_PLACEE sur le Topic → chaque client → si la version est plus récente : ligne du marché, prix, meneur, graphique mis à jour.

**10. Compte à rebours à zéro.** Le client affiche « Clôture… » et désactive le bouton — **c'est seulement de l'affichage**. L'horloge du serveur décide : une offre encore valable pour le serveur est acceptée (et prolonge l'enchère), sinon la minuterie clôture dans les 500 ms.

**11. Prolongation anti-sniping.** Offre acceptée avec moins de 10 s restantes → `fin = maintenant + 10 s`, **dans la même section verrouillée que l'offre** → OFFRE_PLACEE porte `prolongee = true` et la nouvelle fin → tous les comptes à rebours repassent à 0:10.

**12. Clôture et gagnant.** Toutes les 500 ms, `GestionnaireEncheres.cloturerEncheresExpirees()` → pour chaque enchère : verrou, puis nouvelle vérification (encore ouverte ? fin dépassée ?) → statut CLOSED → vendue au meneur s'il y a des offres et que la réserve est atteinte, sinon invendue → ENCHERE_CLOTUREE (Topic), ENCHERE_GAGNEE (Queue du gagnant), ENCHERE_VENDUE / ENCHERE_INVENDUE (Queue du vendeur).

## 5. Concurrence et synchronisation

**Threads serveur :** threads d'appels RMI (autant que d'appels en cours), 1 thread de minuterie, 1 thread de publication JMS.
**Threads client :** thread JavaFX (seul autorisé à toucher l'écran), petit pool pour les appels RMI, thread de livraison JMS, thread de battement de cœur.

| Donnée partagée | Utilisée par | Protection | Pourquoi |
|---|---|---|---|
| Table des enchères | Threads RMI, minuterie | `ConcurrentHashMap` (ajouts uniquement) | Lecture, ajout et parcours sûrs sans verrou global |
| Identifiants | Threads RMI | `AtomicLong.incrementAndGet()` | Atomique sans verrou |
| **État d'une enchère** (prix, meneur, offres, fin, statut, version) | Threads RMI, minuterie | **Verrou propre à l'enchère : `synchronized (enchere)`, écrit uniquement dans `GestionnaireEncheres`** | « Vérifier puis modifier » doit être une seule étape atomique |
| Sessions | Threads RMI, expiration | `ConcurrentHashMap.putIfAbsent` / `compute` | Un pseudo ne peut pas être connecté deux fois |
| Session et producteurs JMS | Thread de publication seul | Confinement à un thread | Une `Session` JMS n'est **pas** thread-safe |
| État de l'IHM | Thread JavaFX seul | Confinement + `Platform.runLater` | Règle de JavaFX |

### Placer une offre en une étape atomique (pseudo-code)

```
Enchere e = encheres.get(id);                  // table concurrente, pas de verrou
synchronized (e) {                             // UN verrou par enchère
    long now = clock.millis();                 // l'heure est lue DANS le verrou
    si statut != OPEN ou now >= fin           → refus ENCHERE_CLOTUREE
    si enchérisseur == vendeur                → refus PROPRE_ENCHERE
    si enchérisseur == meneur                 → refus DEJA_MENEUR
    minimum = (aucune offre) ? prixDépart : prix + pas
    si montant < minimum                      → refus MONTANT_TROP_BAS(minimum)
    // ---- toutes les vérifications sont passées : on modifie ----
    ancien = meneur
    prix = montant ; meneur = enchérisseur ; offres.add(...) ; version++
    si fin - now < FENÊTRE_ANTI_SNIPING       → fin = now + PROLONGATION
    publicateur.offrePlacee(...)                   // simple mise en file : aucun accès réseau ici
}
```

### Règles qui empêchent les conditions de course

1. **Un verrou par enchère** ; toute lecture *et* toute écriture de l'enchère se fait sous ce verrou (y compris les copies envoyées aux clients : jamais le prix de l'offre N avec le meneur de l'offre N-1). Le verrou garantit aussi la visibilité des valeurs entre threads.
2. **D'abord vérifier, ensuite modifier** : un refus ne laisse rien à moitié fait.
3. **L'heure est lue sous le verrou** : la justesse ne dépend pas de la précision de la minuterie, car chaque offre vérifie elle-même l'échéance.
4. **Aucun accès réseau sous verrou**, seulement une mise en file. Comme cette file est vidée dans l'ordre par un seul thread, **les événements sortent dans l'ordre exact d'acceptation des offres**.
5. **Jamais deux verrous d'enchère à la fois** → interblocage impossible.
6. **Données immuables** (`record`) entre threads et sur le réseau.
7. **Le client ignore les événements dont la version n'est pas plus récente.**

**Enchère automatique (phase 6).** Les réponses automatiques sont calculées dans `Enchere.appliquerOffre` / `definirEnchereAuto`, donc **sous le même verrou** que l'offre qui les déclenche : l'offre manuelle et toutes les offres automatiques qu'elle provoque forment une seule opération atomique, publiées dans l'ordre. Règle : le plus haut maximum gagne au maximum de l'autre + un pas (plafonné à son propre maximum) ; à égalité, le premier inscrit. Les maximums sont secrets : chaque client ne reçoit que le sien (`DetailsEnchere.monMaximumAuto`).

**Alternatives écartées :** un `synchronized` sur tout le service (correct, mais des enchères différentes s'attendraient mutuellement) ; `ReentrantLock` (ses options — délai, équité — sont inutiles ici) ; transaction de base de données (pas de base) ; mises à jour sans verrou par compare-and-swap (correctes mais plus difficiles à expliquer) ; `volatile` ou `Collections.synchronizedList` (ne rendent pas « vérifier puis modifier » atomique).

**Preuve :** `OffresConcurrentesTest` lance des dizaines de threads libérés au même instant (`CountDownLatch`), répété 50 fois, et vérifie les invariants. `CourseClotureOffresTest` fait s'affronter offres et clôture avec une horloge injectée.

## 6. Structure des paquets

Tout le projet est en français : **noms des modules, paquets, classes, méthodes**, commentaires, messages et IHM. Seuls les mots imposés par Java restent en anglais (`Remote`, `RemoteException`, suffixe `…Exception`, `…Test`).

```
livebid/                                   POM parent, mvnw, scripts .cmd, README.md, docs/
├── livebid-commun/                        le contrat : le MÊME jar côté serveur et client
│   └── tn.fss.livebid.commun
│       ├── distant/     ServiceEncheres                      (interface distante RMI)
│       ├── dto/         InfosSession, DemandeNouvelleEnchere, ResumeEnchere, DetailsEnchere, VueOffre, RecuOffre
│       ├── exception/   ExceptionLiveBid, OffreRefuseeException (+ RaisonRefus), PseudoDejaUtiliseException,
│       │                SessionInvalideException, EnchereIntrouvableException, ValidationException
│       ├── evenement/   EvenementEnchere, NotificationUtilisateur, TypeEvenement, TypeNotification
│       └── messagerie/  Destinations, LocalisateurJndi, CodecMessages                             
│       resources/       jndi.properties
├── livebid-serveur/
│   └── tn.fss.livebid.serveur
│       ├── ServeurLiveBid                   main : ordre de démarrage + arrêt propre
│       ├── config/      ConfigServeur, ParametresEncheres
│       ├── domaine/     Enchere, Offre, StatutEnchere, EtatEnchere, ResultatOffre, ResultatCloture
│       ├── service/     GestionnaireEncheres, GestionnaireSessions, MinuterieServeur
│       ├── distant/     ServiceEncheresImpl, ConvertisseurDto
│       └── messagerie/  PublicateurEvenements (interface), PublicateurJms
└── livebid-client/
    └── tn.fss.livebid.client
        ├── ApplicationClient, LanceurClient
        ├── distant/     PasserelleRmi, ServeurIndisponibleException   appels RMI ; RemoteException → panne
        ├── outils/      ClientConsole        client texte de test (phase 2)
        ├── messagerie/  AbonneEvenements     Topic + Queue privée
        ├── service/     ServicesClient       SEULE classe appelée par l'IHM ; travail hors thread JavaFX
        ├── etat/        MagasinEncheres, LigneEnchere, MagasinNotifications, EtatConnexion, HorlogeServeur
        └── ihm/         VueConnexion, VuePrincipale, VueMarche, VueDetailEnchere, DialogueNouvelleEnchere,
                         PanneauNotifications, BarreEtat, Formats, composant/{Voyant, ZoneToasts}
```

**Règles de dépendance :** le client dépend de `commun`, le serveur dépend de `commun`, **le client ne dépend jamais du serveur**. L'IHM n'importe jamais `java.rmi` ni `jakarta.jms`. Les paquets `domaine` et `service` n'importent ni RMI ni JMS : `GestionnaireEncheres` ne connaît que l'interface `PublicateurEvenements`, ce qui permet de tester règles et verrous sans broker.

## 7. Pile technique

| Couche | Choix | Version | Raison |
|---|---|---|---|
| JDK | Oracle JDK | 25.0.2 | Autorisé (≥ 1.8) ; ActiveMQ 6 exige 17+, JavaFX 25 exige 23+. JDK 8 n'est requis que pour CORBA, non utilisé |
| Build | Maven 3 modules + wrapper (`mvnw`) | Maven 3.9.9 | Contrat partagé ; build reproductible sans installer Maven |
| RMI | `java.rmi` | JDK | Intégré. **Pas de SecurityManager** : supprimé depuis JDK 24, et inutile sans chargement de classes à distance |
| API JMS | Jakarta Messaging | 3.1 (`jakarta.jms`) | Ce qu'implémente ActiveMQ 6 |
| Broker | ActiveMQ Classic autonome | 6.3.3 | Déjà installé, vu en TP, compatible JDK 17/21/25 |
| Client JMS | `org.apache.activemq:activemq-client` | 6.3.3 | Même version que le broker ; contient la fabrique JNDI |
| JNDI | `javax.naming` + `ActiveMQInitialContextFactory` | JDK | Piège classique : **`jakarta.jms` mais `javax.naming`** (JNDI fait partie de Java SE) |
| IHM | OpenJFX `javafx-controls` | 25.0.1 | Graphiques inclus ; vues en Java + une feuille CSS, sans FXML |
| Tests | JUnit Jupiter | 5.11 | Tests unitaires et de concurrence |
| **Non utilisés** | Spring, base de données, Lombok, FXML, bibliothèques JSON/thèmes | — | Chacun serait à expliquer sans rapporter de points |

## 8. Interface graphique

1. **Connexion** : hôte du serveur, pseudo (3 à 20 caractères). Étapes affichées : « Serveur d'enchères (RMI) ✓ → Broker (JMS) ✓ → Chargement ✓ ». Erreurs claires : pseudo déjà connecté, serveur ou broker injoignable.
2. **Fenêtre principale** (min. 900×600) : en-tête (pseudo, voyants RMI/JMS, « + Nouvelle enchère », alertes) ; **marché** à gauche (comptes à rebours en direct, couleurs « bientôt finie » / « terminée », étiquettes « À moi / En tête / Surenchéri ») ; **détail** à droite (gros prix, meneur, compte à rebours rouge sous 10 s, badge « PROLONGÉE », champ pré-rempli au minimum, bouton « +pas », bouton « Enchérir », message de retour, historique / graphique) ; **barre d'état**.
3. **Nouvelle enchère** : titre, description, prix de départ, pas, durée (1 / 2 / 5 / 15 min), prix de réserve optionnel ; erreurs à côté de chaque champ.

Aucun appel RMI sur le thread JavaFX (tâches `Task`), messages JMS remis au thread JavaFX par `Platform.runLater`, un seul minuteur de 200 ms pour tous les comptes à rebours.

## 9. Plan de développement

| Phase | Contenu | Terminé quand |
|---|---|---|
| 0 — Mise en place ✅ | POM parent + 3 modules, wrapper, `jndi.properties`, docs | `mvnw clean verify` passe, fenêtre JavaFX, broker démarré |
| 1 — Domaine et verrous ✅ | `Enchere`, `GestionnaireEncheres`, anti-sniping, clôture, réserve, tests de concurrence | Tous les tests passent, 50 répétitions |
| 2 — RMI ✅ | Interface distante, DTO, exceptions, `ServiceEncheresImpl`, sessions, registre | Deux processus enchérissent l'un contre l'autre |
| 3 — JMS + JNDI + clôture ✅ | `LocalisateurJndi`, `CodecMessages`, publication sur thread dédié, `MinuterieServeur`, abonné client | Tout le cœur fonctionne sans IHM |
| 4 — IHM ✅ | Trois écrans, comptes à rebours, notifications, CSS | Scénario complet depuis l'IHM, 3 clients |
| 5 — Robustesse ✅ | Reconnexion broker + resynchronisation, serveur indisponible, battements de cœur, arrêt propre | Pannes testées une par une |
| 6 — Avancé ✅ | Proxy bidding, graphique, filtres | Si dans les temps |
| 7 — Campagne de tests | Checklist complète, deux machines si possible | Résultats honnêtes dans `docs/TESTING.md` |
| 8 — README + vidéo | README final, schéma, vidéo de 2 min 30 | Vidéo prête |
| 9 — Soutenance + dépôt | Révision des questions, dépôt le samedi | Déposé avant le dimanche 06/12 à 23h59 |

## 10. Risques principaux

| Risque | Parade |
|---|---|
| Le temps (entretien la semaine du 30/11) | Cœur d'abord, phases courtes, commits quotidiens |
| `Session` JMS utilisée par plusieurs threads | Un seul thread de publication |
| IHM figée | Appels RMI en arrière-plan, mises à jour par `Platform.runLater` |
| Double attribution / mise à jour perdue | Vérifier-puis-modifier sous un seul verrou + tests de concurrence |
| RMI entre deux PC | `-Djava.rmi.server.hostname`, port d'export fixe, pare-feu Windows |
| Broker arrêté | Transport `failover:`, voyant d'état, resynchronisation par RMI |
| Sujet jugé « classique » | Anti-sniping, notifications hors ligne, proxy bidding |
| Équilibre du binôme (1 pt) | Contributions réelles et traçables de chaque membre |

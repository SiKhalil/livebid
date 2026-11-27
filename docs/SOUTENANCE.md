# LiveBid — Préparation de la soutenance

> Entretien : **réponses aux questions (2 pts)** + **maîtrise des technologies réparties (2 pts)** + présence (1 pt).
> Chaque membre du binôme doit pouvoir répondre à **toutes** ces questions, pas seulement sur « sa » partie.
> Les réponses ci-dessous sont des modèles : reformulez-les avec vos mots.

## 1. Présentation en une minute

LiveBid est une salle des ventes répartie. Trois types de processus : des **clients JavaFX**, un **serveur**, un **broker ActiveMQ**.
- **RMI** pour les commandes qui attendent une réponse (connexion, création, offre, enchère automatique).
- **JMS** pour ce qui est poussé : un **Topic** public (prix en direct) et une **Queue** privée par utilisateur (surenchéri, gagné, vendu), persistante.
- **JNDI** pour trouver la fabrique de connexions et les destinations par leur nom (`jndi.properties`).
- Le serveur garantit la cohérence avec **un verrou par enchère** ; l'IHM ne se bloque jamais (appels en arrière-plan).

## 2. Le code à savoir montrer (2 minutes)

| Question probable | Fichier à ouvrir | Ce qu'il faut pointer |
|---|---|---|
| « Montrez l'interface distante » | `livebid-commun/.../distant/ServiceEncheres.java` | `extends Remote`, `throws RemoteException`, exceptions métier |
| « Où est créé le registre ? » | `livebid-serveur/.../ServeurLiveBid.java` → `demarrer()` | `exportObject`, `createRegistry`, `rebind` |
| « Où le client trouve-t-il le serveur ? » | `livebid-client/.../distant/PasserelleRmi.java` | `LocateRegistry.getRegistry(...).lookup(...)` |
| « Où est la synchronisation ? » | `livebid-serveur/.../service/GestionnaireEncheres.java` → `placerOffreAvecReponses` | `synchronized (enchere)`, heure lue sous le verrou, mise en file |
| « Où sont les règles ? » | `livebid-serveur/.../domaine/Enchere.java` → `appliquerOffre` | vérifier d'abord, modifier ensuite ; anti-sniping ; enchère automatique |
| « Où publiez-vous en JMS ? » | `livebid-serveur/.../messagerie/PublicateurJms.java` | thread dédié, Topic `NON_PERSISTENT`, Queue `PERSISTENT` |
| « Où recevez-vous ? » | `livebid-client/.../messagerie/AbonneEvenements.java` | `setMessageListener` sur le Topic et sur la Queue privée |
| « Où est JNDI ? » | `livebid-commun/src/main/resources/jndi.properties` + `LocalisateurJndi.java` | `new InitialContext()`, `lookup("FabriqueConnexionsLiveBid")` |
| « Comment l'IHM évite-t-elle de geler ? » | `livebid-client/.../service/ServicesClient.java` → `executer` | `Task` + `setOnSucceeded`, `Platform.runLater` |
| « Prouvez que la concurrence est correcte » | `livebid-serveur/src/test/.../OffresConcurrentesTest.java` | 50 threads, `CountDownLatch`, ×50 répétitions |

## 3. Questions et réponses

### Architecture

**Où est l'aspect réparti ?**
Trois types de processus distincts (broker, serveur, clients), qui ne communiquent que par le réseau (RMI sur TCP, JMS/OpenWire sur TCP) et peuvent être sur des machines différentes. L'état officiel est sur le serveur ; les clients ne font qu'afficher.

**Pourquoi trois modules Maven ?**
`livebid-commun` contient le **contrat** : RMI exige que l'interface distante et les objets échangés existent à l'identique des deux côtés. Le serveur et le client en dépendent ; le client ne dépend jamais du serveur.

**Pourquoi pas de base de données ?**
Ce n'est pas l'objet du cours et cela rapprocherait le projet d'une application de « gestion ». Limite assumée : un redémarrage du serveur efface les enchères (les clients sont renvoyés à la connexion). Amélioration naturelle : persistance.

### RMI

**Pourquoi RMI ?**
Les commandes (offre, création) demandent une **réponse immédiate et typée** : acceptée, ou refusée avec la raison. RMI donne un contrat Java (interface), transporte paramètres et exceptions, et fournit le registre pour la découverte. Aucun protocole à inventer.

**Qu'est-ce qu'un stub ? Et un skeleton ?**
Le stub est un proxy côté client qui implémente l'interface distante : il sérialise l'appel, l'envoie, attend et désérialise la réponse. Depuis Java 5 il est généré dynamiquement (plus de `rmic`) — notre test `cEstUnStub` le montre. Les skeletons ne sont plus nécessaires depuis le JDK 1.2 (le serveur répartit les appels par réflexion).

**À quoi sert le registre ? Les appels passent-ils par lui ?**
Il associe un nom (`LiveBidService`) au stub. Le client ne l'utilise qu'une fois (`lookup`) ; ensuite, les appels vont directement au port de l'objet exporté (1100).

**`RemoteException` et exceptions métier ?**
`RemoteException` = panne technique (réseau, serveur arrêté). `OffreRefuseeException`, `SessionInvalideException`… = refus métier, déclarés dans l'interface et transportés par RMI avec leurs champs (raison, minimum).

**Les objets échangés ?**
Des `record` sérialisables : RMI transmet les objets non distants **par copie**. Immuables, donc sûrs entre threads.

**Pourquoi pas de SecurityManager ?**
Il a été retiré de Java (JDK 24+) et ne servait qu'à télécharger du code distant ; ici les deux côtés ont le jar commun.

**`java.rmi.server.hostname` ?**
L'adresse que le serveur inscrit dans ses stubs. Sur deux machines, il faut l'IP du réseau local, sinon le client recevrait une adresse inutilisable.

### JMS

**Pourquoi JMS ?**
Les événements doivent atteindre **beaucoup de clients** sans que le serveur sache qui est connecté, et certains doivent attendre un utilisateur absent. Le broker découple producteur et consommateurs dans le temps et dans l'espace.

**Topic ou Queue ?**
Topic : publish/subscribe, chaque abonné connecté reçoit sa copie — pour les prix publics. Queue : point à point, chaque message est remis à un seul consommateur et stocké jusqu'à lecture — pour les notifications privées.

**Persistant ou non ?**
Topic `NON_PERSISTENT` : un ancien prix ne vaut rien ; un client qui revient recharge l'état par RMI. Queue `PERSISTENT` : une notification ne doit pas se perdre (stockée sur disque par le broker). Durée de vie 24 h.

**Pourquoi `MapMessage` ?**
`ObjectMessage` impose que les clients aient nos classes et ActiveMQ refuse par défaut de désérialiser des classes non déclarées « de confiance ». JSON demanderait une bibliothèque. `MapMessage` : clé/valeur typées, sans dépendance.

**Pourquoi un thread dédié à la publication ?**
Une `Session` JMS n'est pas thread-safe, alors que les offres arrivent sur de nombreux threads RMI. Les threads RMI déposent seulement le message dans une file ; un seul thread l'envoie. Conséquences : aucun accès réseau sous verrou, et les messages partent dans l'ordre exact des offres.

**Le broker tombe ?**
Les enchères continuent (RMI + état serveur ne dépendent pas du broker). Les événements attendent dans la file du serveur ; le transport `failover:` reconnecte tout seul ; les clients se resynchronisent par RMI. Démontré en direct.

**Pourquoi un identifiant d'instance dans les notifications ?**
Les Queues persistantes survivent au redémarrage du serveur, mais pas les enchères (en mémoire). Sans filtre, un utilisateur recevait de vieilles notifications sur des enchères disparues — défaut trouvé par nos tests et corrigé.

### JNDI

**Pourquoi JNDI ?**
Le code ne connaît que des **noms logiques** (`FabriqueConnexionsLiveBid`, `EvenementsEncheres`) ; l'adresse du broker et la classe du fournisseur sont dans `jndi.properties`. Changer de broker = changer la configuration, sans recompiler. C'est la manière standard d'obtenir les « objets administrés » JMS.

**Le registre RMI n'est-il pas déjà un annuaire ?**
Si. JNDI aurait pu l'unifier, mais cela ajoutait un second fournisseur JNDI sans bénéfice ; nous montrons explicitement le registre RMI (critère de la grille) et JNDI pour JMS.

**`jakarta.jms` mais `javax.naming` ?**
ActiveMQ 6 implémente Jakarta Messaging (nouveau nom de JMS), tandis que JNDI fait partie de Java SE et n'a pas changé de paquet.

### Concurrence et synchronisation

**Deux offres arrivent en même temps ?**
Les deux threads RMI tentent `synchronized (enchere)`. Le premier vérifie et applique ; le second est vérifié contre le **nouvel** état et refusé s'il est trop bas. Le verrou fixe l'ordre ; aucune mise à jour perdue.

**Pourquoi un verrou par enchère et pas un `synchronized` global ?**
Un verrou global serait correct mais ferait attendre des offres sur des enchères différentes. Un verrou par enchère les laisse avancer en parallèle.

**Interblocage possible ?**
Non : une opération ne prend jamais deux verrous d'enchère à la fois, et ne fait aucun accès réseau en tenant le verrou.

**Pourquoi lire l'heure sous le verrou ?**
Pour qu'une offre ne puisse pas passer la vérification d'échéance juste après une clôture. Chaque offre vérifie elle-même l'échéance : la justesse ne dépend pas de la précision de la minuterie.

**Clôture et dernière offre simultanées ?**
Même verrou, heure relue dedans. Soit l'offre passe avant (et l'anti-sniping prolonge, donc la minuterie ne clôt pas), soit la clôture passe avant (et l'offre est refusée). Testé 50 fois (`CourseClotureOffresTest`).

**Quelles autres structures ?**
`ConcurrentHashMap` pour la table des enchères et les sessions (`compute` atomique pour le pseudo unique), `AtomicLong` pour les identifiants, `volatile` pour la dernière activité d'une session.

**Pourquoi pas `ReentrantLock` ?**
Ses options (délai, équité, plusieurs conditions) sont inutiles ici ; `synchronized` est plus simple et se libère automatiquement en cas d'exception.

**Comment le prouvez-vous ?**
50 threads libérés au même instant par un `CountDownLatch`, répétés 50 fois ; on vérifie l'historique, le prix, les versions et l'ordre des événements. Test de charge : 5000 offres de 50 clients, aucun événement JMS perdu ni désordonné.

### Enchère automatique et anti-sniping

**Comment fonctionne l'anti-sniping ?**
Une offre acceptée à moins de 10 s de la fin repousse la fin à « maintenant + 10 s », dans la même section verrouillée que l'offre ; l'événement transporte la nouvelle échéance.

**Comment fonctionne l'enchère automatique ?**
Maximum secret ; le serveur répond pour vous du minimum nécessaire. Duel : le plus haut maximum gagne au maximum de l'autre + un pas (plafonné), à égalité le premier inscrit. Calculé **sous le même verrou** que l'offre déclencheuse : une seule opération atomique.

**Le maximum est-il secret ?**
Oui : jamais dans les messages JMS, et `consulterEnchere` ne renvoie que celui de l'appelant. Un test RMI le vérifie.

**Comment le gagnant est-il désigné ?**
Le meneur au moment de la clôture, si le prix de réserve est atteint. Pas d'égalité possible : chaque offre doit dépasser la précédente d'au moins un pas.

### Pannes

**Un client plante ?**
RMI n'a pas de connexion visible : la session expire après 30 s sans signe de vie ; ses offres restent valables ; ses notifications l'attendent dans sa Queue.

**Le serveur plante ?**
Le signe de vie (toutes les 10 s) sert de détecteur de pannes : voyant rouge, bouton désactivé. S'il redémarre, l'ancien stub ne marche plus : nouveau `lookup` ; le serveur ne connaît plus le jeton → retour à l'écran de connexion.

**La connexion coupe pendant une offre : l'offre est-elle passée ?**
Impossible à savoir (la réponse a pu se perdre). On relit l'état sur le serveur au retour. Renvoyer la même offre est sans risque : elle serait refusée (« déjà en tête » ou « trop basse »).

**Un serveur bloqué (pas arrêté) ?**
Par défaut RMI attend indéfiniment ; nous fixons un délai de réponse de 15 s. Mesuré : abandon à 15,0 s.

### IHM

**Comment l'IHM évite-t-elle de geler ?**
Chaque appel RMI tourne dans une `Task` sur un autre thread ; le résultat revient sur le thread JavaFX (`setOnSucceeded`). Les messages JMS arrivent sur le thread de JMS et sont repassés avec `Platform.runLater`.

**Comment l'écran se met-il à jour ?**
Les vues observent un modèle de propriétés JavaFX (`MagasinEncheres`) alimenté par RMI et JMS. Règle des versions : une information plus ancienne n'écrase jamais une plus récente.

**Les comptes à rebours ?**
Un seul minuteur côté client, calé sur l'heure du serveur. Aucune requête réseau ; c'est le serveur qui décide.

### Choix et alternatives

**Pourquoi pas des sockets ?**
Il faudrait inventer le format des messages, leur découpage, la corrélation requête/réponse, la diffusion et le stockage hors ligne — c'est-à-dire réécrire RMI et un broker. Les sockets conviennent pour un protocole bas niveau ou des données temps réel très fréquentes.

**Pourquoi pas des callbacks RMI au lieu de JMS ?**
Il faudrait exporter un objet sur chaque client (problèmes de pare-feu), le serveur appellerait chaque client un par un, un client lent ralentirait tout, et rien ne serait gardé pour un absent.

**Pourquoi pas CORBA ?**
Utile pour l'interopérabilité entre langages, qui n'était pas notre besoin ; il impose le JDK 8.

**Qu'amélioreriez-vous ?**
Persistance (base de données), authentification + SSL, plusieurs serveurs (partitionnement des enchères), file de publication bornée, déploiement Docker.

## 4. Pièges à éviter

- Ne jamais dire « ça marche » sans pouvoir le montrer : appuyez-vous sur les tests et `docs/TESTING.md`.
- Ne pas confondre **Topic** et **Queue**, **persistant** et **durable**.
- Ne pas confondre **synchrone** (RMI : j'attends la réponse) et **asynchrone** (JMS : on me pousse l'information).
- Si vous ne savez pas : dire ce que vous savez, puis où regarder dans le code.

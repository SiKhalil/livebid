# LiveBid — Tests

> Ce document indique **ce qui a réellement été testé, comment, et avec quel résultat**.
> Ce qui n'a pas été testé est signalé comme tel.

## 1. Tests automatiques (`.\mvnw.cmd clean install`)

**249 tests, tous au vert** (dernière exécution : phase 6).

| Module | Classe de test | Ce qu'elle vérifie | Nb |
|---|---|---|---|
| commun | `CodecMessagesTest` | Aller-retour objet → `MapMessage` → objet (montants exacts, valeurs absentes) | 3 |
| serveur | `ReglesEnchereTest` | Règles d'une offre (minimum, pas, vendeur, meneur, montants invalides), validation du formulaire, un refus ne change rien | 10 |
| serveur | `AntiSnipingEtClotureTest` | Prolongation, clôture, gagnant, prix de réserve, offre après l'échéance refusée | 9 |
| serveur | `OffresConcurrentesTest` | 50 threads simultanés, ×50 répétitions : une seule offre identique gagne ; historique, prix, versions et ordre des événements toujours cohérents | 100 |
| serveur | `CourseClotureOffresTest` | Offres de dernière milliseconde contre la minuterie, ×50 : jamais d'offre acceptée après la clôture | 50 |
| serveur | `GestionnaireSessionsTest` | Pseudo unique (30 connexions simultanées, ×20), expiration, signe de vie, déconnexion | 27 |
| serveur | `MinuterieServeurTest` | La minuterie clôt seule les enchères expirées et expire les sessions | 1 |
| serveur | `EnchereAutoTest` | Enchère automatique : réponse immédiate, duel (plafonné, égalité), relèvement, refus, chaîne de 3 automatiques ; **30 threads mêlant offres manuelles et automatiques, ×20** | 29 |
| serveur | `ServiceEncheresRmiTest` | **RMI réel** (registre + stub) : scénario complet, exceptions transportées, prix de réserve et **maximum automatique secrets**, 20 clients simultanés, serveur arrêté → `RemoteException` | 8 |
| serveur | `PublicateurJmsTest` | **Broker ActiveMQ réel (embarqué)** : Topic reçu par 2 abonnés, Queue privée, clôture, ordre de 30 offres, notification hors ligne, broker absent au démarrage | 5 |
| client | `AbonneEvenementsTest` | Abonné JMS : Topic + sa seule Queue, notification en attente livrée, broker injoignable → échec rapide | 3 |
| client | `PasserelleRmiPannesTest` | **Détection des pannes** face à un faux serveur RMI arrêté/relancé : injoignable, de nouveau joignable, redémarrage → session perdue, appel pendant la panne | 4 |

`PasserelleRmiPannesTest` dépend du temps : il a été exécuté 5 fois de suite sans échec.

## 2. Essais réels avec plusieurs processus

Broker ActiveMQ 6.3.3, serveur et clients lancés comme **processus séparés** sur une même machine (Windows 11, JDK 25).

| # | Scénario | Résultat observé |
|---|---|---|
| E1 | 3 clients texte : alice crée, bob et carol enchérissent | Offres acceptées / refusées (`MONTANT_TROP_BAS`, `DEJA_MENEUR`) ; journal serveur avec l'adresse de chaque client | ✅ |
| E2 | Diffusion JMS : événements Topic chez les 3 clients | Création, offres, prolongation, clôture reçues partout | ✅ |
| E3 | Notification privée hors ligne (carol déconnectée puis reconnectée) | « surenchéri » livré à la reconnexion | ✅ |
| E4 | Anti-sniping (offre à 6 s de la fin) | « PROLONGÉE, fin dans 10 s » chez tous | ✅ |
| E5 | Broker arrêté pendant une session (clients texte) | « connexion perdue », offre acceptée via RMI, « rétablie » puis événement retardé livré | ✅ |
| E6 | IHM JavaFX : connexion, marché, détail, création, alertes, toasts, clôture | Vérifié sur captures d'écran (outil `OutilCaptures`) | ✅ |
| E7 | IHM — broker absent à la connexion | Voyant JMS rouge ; réabonnement automatique **4,6 s** après le démarrage du broker ; offre suivante reçue en direct | ✅ |
| E8 | IHM — serveur tué brutalement | Voyant RMI rouge en **3,6 s**, bouton « Enchérir » désactivé avec explication | ✅ |
| E9 | IHM — serveur redémarré (état perdu) | Retour à l'écran de connexion en **8,6 s**, message « Le serveur a redémarré… » | ✅ |
| E10 | `client.cmd` ouvre la fenêtre JavaFX | Fenêtre « LiveBid — enchères en temps réel » ouverte, sans erreur | ✅ |
| E11 | IHM — enchère automatique de bob (max 450), offre manuelle d'alice à 320 via les contrôles de l'écran | Offre acceptée puis aussitôt dépassée (bob automatique à 330), message orange explicite | ✅ |
| E12 | IHM — alice active une enchère automatique à 500 | Duel gagné à 460 (450 + 10) ; « (automatique) » dans l'historique ; maximum affiché à alice seule | ✅ |

E7 à E9 sont rejouables avec l'outil de test `OutilScenarioPannes` (sources de test du module client).

## 3. Non testé à ce jour (honnêtement)

- Démo sur **deux machines** différentes (RMI avec `java.rmi.server.hostname`, pare-feu Windows).
- Coupure réseau **pendant** l'envoi d'une offre (message « l'offre n'a peut-être pas été reçue ») : code écrit, scénario difficile à provoquer, non observé.
- Fermeture de la fenêtre pendant que le serveur est injoignable (déconnexion limitée à 3 s) : non mesuré.
- Utilisation manuelle prolongée de l'IHM (souris et clavier) par une personne : à faire avant la vidéo.

## 4. Limites connues

- **État du serveur en mémoire** : un redémarrage du serveur efface les enchères (les clients sont renvoyés à la connexion).
- Si le broker reste arrêté longtemps, les événements en attente s'accumulent en mémoire dans le serveur (file non bornée).
- Pas d'authentification par mot de passe : le pseudo identifie l'utilisateur.

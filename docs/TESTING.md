# LiveBid — Tests

> Ce document indique **ce qui a réellement été testé, comment, et avec quel résultat**.
> Ce qui n'a pas été testé est signalé comme tel.

## 1. Tests automatiques (`.\mvnw.cmd clean install`)

**251 tests, tous au vert** (les 250 premiers exécutés **3 fois de suite sans échec** pendant la phase 7 ; le 251ᵉ a été ajouté avec la correction décrite plus bas).
Compilation avec `-Xlint:all` : **aucun avertissement**.

| Module | Classe de test | Ce qu'elle vérifie | Nb |
|---|---|---|---|
| commun | `CodecMessagesTest` | Aller-retour objet → `MapMessage` → objet (montants exacts, valeurs absentes) | 3 |
| serveur | `ReglesEnchereTest` | Règles d'une offre (minimum, pas, vendeur, meneur, montants invalides), validation du formulaire, un refus ne change rien | 10 |
| serveur | `AntiSnipingEtClotureTest` | Prolongation, clôture, gagnant, prix de réserve, offre après l'échéance refusée | 9 |
| serveur | `OffresConcurrentesTest` | 50 threads simultanés, ×50 répétitions : une seule offre identique gagne ; historique, prix, versions et ordre des événements toujours cohérents | 100 |
| serveur | `CourseClotureOffresTest` | Offres de dernière milliseconde contre la minuterie, ×50 : jamais d'offre acceptée après la clôture | 50 |
| serveur | `EnchereAutoTest` | Enchère automatique : réponse immédiate, duel (plafonné, égalité), relèvement, refus, chaîne de 3 automatiques, pas de fausse alerte « surenchéri » quand l'automatique reprend aussitôt la tête ; **30 threads mêlant offres manuelles et automatiques, ×20** | 30 |
| serveur | `GestionnaireSessionsTest` | Pseudo unique (30 connexions simultanées, ×20), expiration, signe de vie, déconnexion | 27 |
| serveur | `MinuterieServeurTest` | La minuterie clôt seule les enchères expirées et expire les sessions | 1 |
| serveur | `ServiceEncheresRmiTest` | **RMI réel** (registre + stub) : scénario complet, exceptions transportées, prix de réserve et maximum automatique secrets, 20 clients simultanés, serveur arrêté → `RemoteException` | 8 |
| serveur | `PublicateurJmsTest` | **Broker ActiveMQ réel (embarqué)** : Topic reçu par 2 abonnés, Queue privée, clôture, ordre de 30 offres, notification hors ligne, broker absent au démarrage | 5 |
| client | `AbonneEvenementsTest` | Abonné JMS : Topic + sa seule Queue, notification en attente livrée, broker injoignable → échec rapide, **notifications d'un démarrage précédent du serveur ignorées** | 4 |
| client | `PasserelleRmiPannesTest` | **Détection des pannes** face à un faux serveur RMI arrêté/relancé : injoignable, de nouveau joignable, redémarrage → session perdue, appel pendant la panne (exécuté 5 fois de suite sans échec) | 4 |

## 2. Essais réels avec plusieurs processus

Broker ActiveMQ 6.3.3, serveur et clients lancés comme **processus séparés** (Windows 11, JDK 25).

| # | Scénario | Résultat observé | |
|---|---|---|---|
| E1 | 3 clients texte : alice crée, bob et carol enchérissent | Offres acceptées / refusées (`MONTANT_TROP_BAS`, `DEJA_MENEUR`) ; journal serveur avec l'adresse de chaque client | ✅ |
| E2 | Diffusion JMS : événements Topic chez les 3 clients | Création, offres, prolongation, clôture reçues partout | ✅ |
| E3 | Notification privée hors ligne (carol déconnectée puis reconnectée) | « surenchéri » livré à la reconnexion | ✅ |
| E4 | Anti-sniping (offre à 6 s de la fin) | « PROLONGÉE, fin dans 10 s » chez tous | ✅ |
| E5 | Broker arrêté pendant une session (clients texte) | « connexion perdue », offre acceptée via RMI, « rétablie » puis événement retardé livré | ✅ |
| E6 | IHM JavaFX : connexion, marché, détail, création, alertes, toasts, clôture | Vérifié sur captures d'écran (outil `OutilCaptures`) | ✅ |
| E7 | IHM — broker absent à la connexion | Voyant JMS rouge ; réabonnement automatique **4,6 s** après le démarrage du broker | ✅ |
| E8 | IHM — serveur tué brutalement | Voyant RMI rouge en **3,6 s**, bouton « Enchérir » désactivé avec explication | ✅ |
| E9 | IHM — serveur redémarré (état perdu) | Retour à l'écran de connexion en **8,6 s**, message « Le serveur a redémarré… » | ✅ |
| E10 | `client.cmd` ouvre la fenêtre JavaFX | Fenêtre ouverte, sans erreur | ✅ |
| E11 | IHM — enchère automatique de bob (max 450), offre manuelle d'alice à 320 via les contrôles | Offre acceptée puis aussitôt dépassée (bob automatique à 330), message orange explicite | ✅ |
| E12 | IHM — alice active une enchère automatique à 500 | Duel gagné à 460 ; « (automatique) » dans l'historique ; maximum affiché à alice seule | ✅ |
| E13 | **Mode réseau** : serveur lancé avec `-Djava.rmi.server.hostname=192.168.1.149`, clients connectés à `192.168.1.149` (RMI **et** broker par l'IP, pas `localhost`) | Tout fonctionne ; le journal serveur montre les clients venant de `192.168.1.149` | ✅ |
| E14 | **Charge** : 20 enchérisseurs × 50 offres, 5 observateurs JMS (`OutilCharge`) | 1000 offres en 0,74 s ; 479 acceptées, 521 refusées (course perdue), **0 erreur** ; médiane RMI 2,8 ms ; **les 5 observateurs ont reçu tous les événements, dans l'ordre, sans trou** | ✅ |
| E15 | **Charge** : 50 enchérisseurs × 100 offres | 5000 offres en 1,8 s ; 1909 acceptées, 0 erreur ; médiane 1,9 ms, 95e centile 48 ms ; **aucun événement perdu ni désordonné** | ✅ |
| E16 | Serveur **bloqué** (répond à la connexion, plus jamais aux offres) — `OutilDelais` | L'offre échoue après **15,0 s** avec un message clair (au lieu d'attendre indéfiniment) | ✅ |
| E17 | Fermeture de l'application pendant une déconnexion bloquée | L'application rend la main après **3,0 s** | ✅ |
| E18 | **Deux machines** : Windows 11 (broker, serveur annoncé sur `192.168.1.149`, client alice) et **Ubuntu dans VirtualBox** (client bob, autre système, autre JVM), reliés par le réseau | bob se connecte à `192.168.1.149` (RMI 1099, JMS 61616) ; son offre de 250 est aussitôt dépassée par l'enchère automatique d'alice (260) ; son offre de 310 le met en tête ; alice reçoit « surenchéri » sur l'autre machine ; clôture visible des deux côtés. **Enregistré** : [docs/test-deux-machines.mp4](test-deux-machines.mp4) (62 s) | ✅ |
| E19 | **Vérification de l'IHM** (checklist ci-dessous) sur la vraie application, avec de **vrais clics de souris** et de vraies touches (Entrée, Alt+F4) envoyés par le système — outil `OutilVerificationIhm` | **36 vérifications sur 36 réussies**, après correction des 2 défauts décrits plus bas | ✅ |
| E20 | **Vidéo de présentation** jouée de bout en bout sur les vrais clients (création, offres, refus, enchère automatique, alerte privée, anti-sniping, clôture, panne et retour du broker) — outil `OutilVideoDemo` | Scénario complet sans erreur ; vidéo commentée et sous-titrée de 2 min 48 : [video-presentation.mp4](video-presentation.mp4) | ✅ |

### Défauts trouvés et corrigés pendant la campagne

**E13** a révélé un vrai problème : à la connexion, un utilisateur recevait de **vieilles notifications** de sessions de test précédentes. Les Queues sont persistantes, donc elles survivent au redémarrage du serveur, alors que les enchères (en mémoire) disparaissent.
**Correction :** chaque démarrage du serveur a un identifiant d'instance, transmis à la connexion et inscrit dans chaque notification ; le client ignore celles d'une instance précédente (test automatique ajouté). Les notifications expirent en outre après 24 h dans le broker.

**E19** en a révélé deux autres :

1. **Fausse alerte « surenchéri ».** Quand bob, qui mène avec une enchère automatique, reçoit une offre de carol, le serveur répond aussitôt pour lui, dans la même opération. bob recevait pourtant « Vous avez été surenchéri » alors qu'il n'avait jamais perdu la tête.
   **Correction :** au moment d'annoncer les offres d'une même opération (`GestionnaireEncheres.annoncer`), on ne prévient pas un ancien meneur qui finit en tête. L'historique, lui, reste complet. Test ajouté dans `EnchereAutoTest`.
2. **Textes coupés dans une fenêtre de taille minimale (900 × 600) avec les alertes ouvertes.** Le panneau d'alertes prenait sa largeur au marché et au détail : filtres tronqués, cartes du marché coupées (prix invisibles, barre de défilement horizontale).
   **Correction :** le panneau d'alertes s'ouvre désormais **en tiroir par-dessus** le détail ; les filtres passent à la ligne si besoin ; le prix et le badge d'une carte ne sont jamais coupés (le titre passe à la ligne). Vérifié par l'outil, qui contrôle aussi l'absence de barre de défilement horizontale.

### Checklist de l'IHM (E19)

Exécutée par `OutilVerificationIhm` : les **clics sont de vrais clics de souris** (Robot JavaFX) et Entrée / Alt+F4 de vraies touches ; le texte des champs est écrit par programme (avec un clavier AZERTY, la frappe des chiffres par Robot est peu fiable).

- [x] Connexion : pseudos invalides (vide, 2 lettres, espace, `!`) → bouton grisé ; pseudo déjà pris → message clair ; pseudo valide → fenêtre principale
- [x] Nouvelle enchère : formulaire vide, prix négatif, réserve < départ, titre vide → message rouge et bouton grisé ; formulaire valide → création, toast « Enchère créée »
- [x] Enchérir : montant sous le minimum, texte non numérique → message ; « + pas » (50 → 55) ; la touche Entrée envoie l'offre
- [x] Enchère automatique : maximum invalide, maximum trop bas → message ; activation (le bouton devient « Relever ») ; relèvement ; réponse automatique du serveur à une offre adverse
- [x] Alertes : toast et compteur « Alertes (1) » ; ouverture du panneau (compteur remis à zéro) ; « Tout marquer comme lu »
- [x] Filtres (Toutes, Ouvertes, Mes ventes, En tête) et recherche (sans tenir compte des majuscules)
- [x] Taille minimale 900 × 600 imposée ; aucun texte tronqué ni barre horizontale, alertes fermées puis ouvertes ([capture](captures/taille-minimale-alertes.png))
- [x] Fermeture par Alt+F4 : l'application se termine (en 48 ms) et la session est libérée sur le serveur

### Comment E18 a été réalisé (et sa limite)

La « machine 2 » est une VM Ubuntu (VirtualBox, réseau NAT) sur le même PC : système d'exploitation, JVM et bibliothèques JavaFX différents (Linux), connexion par l'adresse réseau de la machine 1. Les deux côtés ont été pilotés par des outils de test (`OutilTestDeuxMachines`, `OutilBobUbuntu`) qui actionnent les vrais contrôles de l'écran ; les deux écrans ont été enregistrés simultanément (ffmpeg côté Windows, enregistreur intégré de VirtualBox côté Ubuntu) puis assemblés côte à côte.
**Limite :** le trafic de la VM passe par le NAT de VirtualBox (le serveur voit donc l'adresse de l'hôte) ; un test sur deux PC physiques distincts, avec le pare-feu Windows, reste recommandé (procédure ci-dessous).
La notification Ubuntu « Connection failed » visible dans la vidéo provient de la seconde carte réseau de la VM (réseau interne non configuré), sans lien avec LiveBid.

## 3. Pour aller plus loin (facultatif)

### 3.1 Test sur deux PC physiques (en complément de E18)

| Étape | Machine serveur (ex. IP `192.168.1.10`) | Machine cliente |
|---|---|---|
| 1 | Même réseau Wi-Fi que la machine cliente ; noter son IP (`ipconfig`) | — |
| 2 | Autoriser les ports **1099, 1100 et 61616** dans le pare-feu Windows (en administrateur : `netsh advfirewall firewall add rule name="LiveBid" dir=in action=allow protocol=TCP localport=1099,1100,61616`) | — |
| 3 | Démarrer le broker, puis `.\serveur.cmd -Djava.rmi.server.hostname=192.168.1.10` | — |
| 4 | Lancer un client JavaFX local (serveur `localhost`) | Lancer `.\client.cmd`, saisir `192.168.1.10` comme serveur |
| 5 | Créer une enchère | Enchérir ; vérifier que le prix change **en direct** sur les deux écrans |

À consigner ici : date, résultat, problèmes rencontrés. Procédure détaillée et dépannage : [GUIDE.md](GUIDE.md#5-tester-sur-plusieurs-appareils).

## 4. Limites connues

- **État du serveur en mémoire** : un redémarrage du serveur efface les enchères (les clients sont renvoyés à la connexion).
- Si le broker reste arrêté longtemps, les événements en attente s'accumulent en mémoire dans le serveur (file non bornée).
- Pas d'authentification par mot de passe : le pseudo identifie l'utilisateur.
- Coupure réseau **pendant** l'envoi d'une offre : le message « l'offre n'a peut-être pas été reçue » est déclenché par le même mécanisme que E16 (délai dépassé), mais la coupure physique n'a pas été provoquée.

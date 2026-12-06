# LiveBid — Script de la vidéo (2 min 30)

> **Vidéo enregistrée : [video-presentation.mp4](video-presentation.mp4)** (2 min 48, 1920 × 1080, **commentaire audio** et **sous-titres en direct** en français). Elle suit ce déroulé : titre, architecture, puis les vrais clients d'alice et de bob côte à côte (création, offre, refus, enchère automatique, alerte privée, anti-sniping, clôture, panne du broker), et l'écran final.
> Elle a été jouée et filmée automatiquement par l'outil `OutilVideoDemo` (sources de test) : `java … OutilVideoDemo$Lanceur <ffmpeg.exe> <sortie.mp4> <dossier ActiveMQ>`, broker et serveur démarrés.
> Le commentaire a été **enregistré par Fattoum Mohamed Khalil**, puis monté avec [`outils/monter-voix.py`](../outils/monter-voix.py) : la voix est nettoyée (souffle, égalisation, compression, volume normalisé) et légèrement accélérée (× 1,08, sans changer la hauteur) ; chaque passage est calé sur sa scène, l'image étant brièvement figée quand un passage est plus long que sa scène. Les **sous-titres en direct** reprennent le texte dit, mot par mot, pour les personnes qui ne peuvent pas entendre le son.

> Grille : **démonstration claire (2 pts)** + **architecture, justification des choix, interactions et répartition des rôles (2 pts)** + **dépôt à l'heure (1 pt)**. Une présentation sans démo ni recul technique vaut 0.
> Durée imposée : **entre 2 et 3 minutes**. Visez 2 min 30 (≈ 330 mots parlés).

## Préparation (avant d'enregistrer)

1. Arrêter tout, puis lancer `.\demo.cmd` : broker + serveur + 3 clients (alice, bob, carol).
2. Disposer à l'écran : **deux clients côte à côte** (alice à gauche, bob à droite), la console du serveur visible en bas.
3. Préparer une diapositive (ou le schéma Mermaid du README) : **Clients — RMI → Serveur — JMS → Broker → Clients**.
4. Enregistrer avec la barre de jeux Windows (`Win + G`) ou OBS ; micro proche, pièce calme.
5. Faire **une répétition chronométrée** avant la prise finale.

## Déroulé

| Temps | À l'écran | Texte à dire (à adapter avec vos mots) |
|---|---|---|
| **0:00 – 0:15** | Titre : LiveBid, noms, LSI3 1.2 | « Bonjour, nous sommes [noms], LSI3 1.2. Voici LiveBid, une plateforme d'enchères en temps réel répartie, en Java, avec RMI, JMS et JNDI. » |
| **0:15 – 0:45** | Schéma d'architecture | « Trois types de processus, qui peuvent tourner sur des machines différentes : des clients JavaFX, un serveur, et un broker ActiveMQ. **RMI** sert aux commandes qui attendent une réponse — se connecter, créer, enchérir : le client sait immédiatement si son offre est acceptée ou refusée, et pourquoi. **JMS** sert à tout ce qui est poussé vers les clients : un **Topic** diffuse les nouveaux prix à tout le monde, et une **Queue privée** par utilisateur porte ses notifications — elle les garde même s'il est déconnecté. **JNDI** permet de trouver le broker et ses destinations par leur nom, sans rien coder en dur. » |
| **0:45 – 1:05** | Alice crée une enchère « Vélo », 2 minutes | « Alice met un vélo aux enchères. L'appel part en RMI ; le serveur publie l'événement sur le Topic, et l'enchère apparaît chez Bob instantanément, sans qu'il ait rien demandé. » |
| **1:05 – 1:30** | Bob enchérit ; Alice voit le prix changer ; Bob tente une offre trop basse | « Bob enchérit : réponse synchrone, offre acceptée, et Alice voit le prix bouger en direct. Une offre trop basse est refusée par le serveur avec le minimum à respecter. Le serveur vérifie et applique chaque offre en une seule étape, sous un verrou propre à l'enchère : deux offres simultanées ne peuvent jamais corrompre l'état — nos tests le vérifient avec 50 threads lancés au même instant. » |
| **1:30 – 1:55** | Carol active une enchère automatique ; Bob est surenchéri : toast orange | « Carol active une enchère automatique avec un maximum secret : le serveur enchérit pour elle. Bob est surenchéri et reçoit une notification privée par sa Queue JMS. » |
| **1:55 – 2:15** | Fin de l'enchère : une offre à 5 s de la fin → « PROLONGÉE », puis « VENDUE » | « Une offre dans les dernières secondes prolonge l'enchère — c'est l'anti-sniping. À la clôture, le gagnant et la vendeuse sont prévenus. » |
| **2:15 – 2:30** | Arrêter le broker (console) : voyant JMS rouge, une offre passe quand même ; le relancer : voyant vert | « Si le broker tombe, les enchères continuent par RMI ; le direct reprend tout seul à son retour. » |
| **2:30 – 2:45** | Écran final : dépôt GitHub, répartition des rôles | « Le code, la documentation et 251 tests automatiques sont sur GitHub. [Répartition des rôles — **dire la vérité** : qui a fait quoi.] Merci. » |

## Conseils

- **Montrer plutôt que décrire** : chaque phrase d'architecture doit être suivie d'une action visible.
- Garder le curseur de la souris lent ; zoomer (`Win + +`) sur les messages importants si besoin.
- Ne pas lire mot à mot : parler naturellement, à partir de ce plan.
- Vérifier la durée finale : **strictement entre 2:00 et 3:00**.
- Déposer **avant le dimanche 06/12 à 23h59** (1 point) — idéalement la veille.

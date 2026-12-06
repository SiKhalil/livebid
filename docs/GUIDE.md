# LiveBid — Guide rapide

> Le projet en une page : ce qu'il fait, comment le lancer, comment le tester sur un ou plusieurs appareils.

## 1. Le projet en bref

**LiveBid** est une plateforme d'**enchères en temps réel**. Chaque utilisateur ouvre son client JavaFX, met des articles en vente et enchérit ; les prix, les prolongations et les alertes arrivent **instantanément** chez tout le monde.

Trois sortes de programmes, qui peuvent tourner sur des machines différentes :

| Programme | Rôle | Port |
|---|---|---|
| **Broker ActiveMQ** | Fait circuler les messages JMS | 61616 |
| **Serveur LiveBid** | Garde les enchères, applique les règles, publie les événements | 1099 (RMI), 1100 |
| **Client JavaFX** (un par utilisateur) | L'écran de l'utilisateur | — |

| Technologie | À quoi elle sert ici |
|---|---|
| **RMI** | Les commandes qui attendent une réponse : se connecter, créer une enchère, enchérir (« acceptée » ou « refusée, et pourquoi ») |
| **JMS — Topic** | Diffusion à tous : nouvelle enchère, nouveau prix, prolongation, clôture |
| **JMS — Queue** | Alertes privées par utilisateur (surenchéri, gagné, vendu), gardées même s'il est déconnecté |
| **JNDI** | Trouver la fabrique de connexions et les destinations JMS par leur nom (`jndi.properties`) |

Fonctions : prix de réserve, **anti-sniping** (une offre dans les 10 dernières secondes prolonge l'enchère), **enchère automatique** (un maximum secret, le serveur enchérit pour vous), reprise automatique après une panne du broker ou du serveur.

▶ **Vidéo de présentation commentée et sous-titrée** (2 min 48) : [video-presentation.mp4](video-presentation.mp4)

## 2. Ce qu'il faut installer

| Outil | Où | Remarque |
|---|---|---|
| **JDK 25** | https://jdk.java.net ou Oracle | Sur **toutes** les machines |
| **Apache ActiveMQ Classic 6.3.3** | https://activemq.apache.org/components/classic/download | Seulement sur la machine **serveur** |
| Maven | — | Inutile : le projet fournit `mvnw` |

Pour que `demo.cmd` trouve ActiveMQ, une seule fois (puis rouvrir le terminal) :

```powershell
setx ACTIVEMQ_HOME "C:\chemin\vers\apache-activemq-6.3.3"
```

## 3. Lancer sur un seul PC (le plus simple)

Depuis le dossier du projet :

```powershell
.\demo.cmd
```

Cela compile le projet, démarre le broker et le serveur, puis ouvre **3 clients**. Connectez-les avec trois pseudos différents (`alice`, `bob`, `carol`), le serveur restant `localhost`.

Sans `demo.cmd`, chaque programme dans **son propre terminal** :

| Ordre | Quoi | Commande |
|---|---|---|
| 1 | Broker | dans le dossier d'ActiveMQ : `bin\activemq start` |
| 2 | Serveur | `.\serveur.cmd` |
| 3 | Clients (autant que voulu) | `.\client.cmd` |

## 4. Tester

### Tests automatiques (2 minutes)

```powershell
.\mvnw.cmd clean install
```

Résultat attendu : **251 tests, 0 échec** (règles, 50 offres simultanées, anti-sniping, enchère automatique, vrai RMI, vrai broker ActiveMQ, pannes).

### Essai à la main (5 minutes, deux clients)

1. **alice** : « + Nouvelle enchère » → titre `Vélo`, prix `100`, pas `10`, durée 2 minutes → Créer. *Le vélo apparaît aussitôt chez bob.*
2. **bob** : sélectionner le vélo → `100` → Enchérir. *alice voit le prix changer en direct.*
3. **bob** : essayer `105` → refusé, *le minimum est indiqué*.
4. **bob** : Enchère automatique → maximum `300` → Activer.
5. **carol** (3ᵉ client) : enchérir `150` → *le serveur répond aussitôt pour bob à 160.*
6. **carol** : enchérir `400` → *bob reçoit l'alerte « Vous avez été surenchéri ».*
7. Enchérir dans les **10 dernières secondes** → badge *PROLONGÉE*.
8. À la fin : *VENDUE* ; le gagnant et la vendeuse reçoivent une alerte.
9. **Panne** : arrêter le broker → voyant JMS rouge, une offre passe quand même (RMI) ; le relancer → voyant vert, tout se remet à jour seul.

## 5. Tester sur plusieurs appareils

Tous les appareils doivent être **sur le même réseau** (même Wi-Fi ou même partage de connexion).

### Machine serveur (une seule)

1. Trouver son adresse IP : `ipconfig` → ligne « Adresse IPv4 », par exemple `192.168.1.10`.
2. Ouvrir les ports dans le pare-feu Windows (terminal **administrateur**, une seule fois) :
   ```powershell
   netsh advfirewall firewall add rule name="LiveBid" dir=in action=allow protocol=TCP localport=1099,1100,61616
   ```
3. Démarrer le broker : dans le dossier d'ActiveMQ, `bin\activemq start`.
4. Démarrer le serveur **en annonçant son adresse IP** (indispensable, sinon les autres machines reçoivent `127.0.0.1`) :
   ```powershell
   .\serveur.cmd -Djava.rmi.server.hostname=192.168.1.10
   ```
5. Facultatif : un client sur cette machine, `.\client.cmd`, serveur `localhost`.

### Chaque machine cliente

1. Récupérer le projet (`git clone https://github.com/SiKhalil/livebid.git`) et installer le JDK 25 (pas besoin d'ActiveMQ).
2. Lancer le client :
   - Windows : `.\client.cmd`
   - Linux / macOS : `sh ./mvnw -q install -DskipTests` puis `sh ./mvnw -q -pl livebid-client javafx:run`
3. Dans le champ **Serveur**, taper l'adresse IP de la machine serveur (`192.168.1.10`), choisir un pseudo, se connecter.

Le client contacte le serveur (RMI) **et** le broker (JMS) à cette même adresse : le broker doit donc tourner sur la machine serveur.

**Vérifier que ça marche :** créer une enchère sur un appareil, enchérir depuis un autre : le prix doit changer **en direct sur tous les écrans**, et les deux voyants (RMI, JMS) doivent être verts partout.

> Déjà testé : Windows 11 (serveur + client) avec un client **Ubuntu** dans VirtualBox — vidéo [test-deux-machines.mp4](test-deux-machines.mp4). La commande Maven pour Linux ci-dessus suit la même procédure, mais n'a pas été exécutée telle quelle sous Linux (le client Ubuntu du test utilisait les mêmes classes, préparées sous Windows).

### Si ça ne marche pas

| Symptôme | Cause probable | Solution |
|---|---|---|
| « Serveur LiveBid injoignable » à la connexion | Pare-feu, mauvaise IP, ou serveur lancé **sans** son IP | Refaire les étapes 2 et 4 du serveur ; vérifier l'IP avec `ipconfig` ; depuis le client : `Test-NetConnection 192.168.1.10 -Port 1099` |
| Voyant **JMS rouge**, prix pas en direct | Port 61616 fermé, ou broker arrêté | Vérifier le pare-feu (61616) et que le broker tourne ; le client réessaie seul toutes les 10 s |
| « Le pseudo est déjà connecté » | Même pseudo sur deux clients, ou fermeture brutale | Prendre un autre pseudo, ou attendre 30 s |
| Réseau d'école ou public : rien ne passe | Le réseau isole les appareils entre eux | Utiliser le partage de connexion d'un téléphone |

## 6. Où trouver quoi

| Document | Contenu |
|---|---|
| [README.md](../README.md) | Présentation, captures, commandes |
| [ARCHITECTURE.md](ARCHITECTURE.md) | Architecture, flux, concurrence, choix techniques |
| [TESTING.md](TESTING.md) | Tout ce qui a été testé, comment, avec quel résultat |
| [SOUTENANCE.md](SOUTENANCE.md) | Questions-réponses pour l'entretien |
| [VIDEO.md](VIDEO.md) | Déroulé de la vidéo de présentation |

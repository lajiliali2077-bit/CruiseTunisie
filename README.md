# Cruise Tunisie

**Rapport de projet : développement mobile Android, 2026**

## Introduction
Salutations à vous chers lecteurs. Ce projet est né dans le cadre de notre matière Développement Mobile, il part d'une réelle passion et d'un réel besoin que j'éprouve, et j'espère un jour publier pour de vrai sur les app stores;
Cruise Tunisie est une application Android pour les passionnés d'automobile en Tunisie. Elle sert à organiser des
**sorties** en convoi et des **car meets**, à discuter en groupe, à voir ses amis sur une carte et à partager des photos
et des vidéos sur un forum. Elle est écrite en Kotlin, garde ses données en local dans SQLite (Room) et les synchronise
avec Firebase.

<p align="center">
  <img src="docs/screenshots/accueil.jpg" alt="Accueil" width="200">
  <img src="docs/screenshots/sortie-en-direct.jpg" alt="Sortie en direct" width="200">
  <img src="docs/screenshots/carte.jpg" alt="Carte des amis" width="200">
  <img src="docs/screenshots/chat-groupe.jpg" alt="Chat de groupe" width="200">
</p>

**[Télécharger l'application (APK)](https://github.com/lajiliali2077-bit/CruiseTunisie/releases/latest/download/CruiseTunisie.apk)**,
puis suivre la [section 6](#6-installation-et-lancement).

## Sommaire

1. [Contexte et objectifs](#1-contexte-et-objectifs)
2. [Fonctionnalités](#2-fonctionnalités)
3. [Interfaces](#3-interfaces)
4. [Conformité au barème](#4-conformité-au-barème)
5. [Architecture et choix techniques](#5-architecture-et-choix-techniques)
6. [Installation et lancement](#6-installation-et-lancement)
7. [Tests](#7-tests)
8. [Limites connues](#8-limites-connues)

## 1. Contexte et objectifs

Organiser une sortie entre passionnés demande souvent plusieurs outils : une messagerie pour discuter, une application de
cartes pour l'itinéraire, un réseau social pour les photos. Cruise Tunisie les réunit et distingue deux types
d'événements :

- la **sortie** : un convoi avec un départ, des arrêts et une destination ;
- le **car meet** : un rassemblement à un seul endroit, sans itinéraire.

L'application doit rester utilisable hors ligne, séparer les droits des membres et de l'administrateur, et laisser chacun
décider s'il partage sa position.

## 2. Fonctionnalités

### Comptes et rôles
- Inscription avec nom d'utilisateur unique, connexion, session conservée entre deux lancements.
- Rôles globaux **membre** et **administrateur** ; rôles de groupe **propriétaire**, **modérateur** et **membre**.
- Un utilisateur banni passe en lecture seule.

### Événements
- Liste des événements à venir avec recherche, tris et filtres, distance et taux de remplissage.
- Création en 6 étapes : type, détails, date, lieux sur la carte, visibilité, capacité. Pour une sortie, l'itinéraire, la
  distance et la durée sont calculés automatiquement.
- Fiche avec carte, compte à rebours, participants, inscription, et accès à Google Maps, Waze, l'agenda, le partage, l'appel
  ou le SMS à l'organisateur (si celui-ci a donné son numéro).
- Sortie en direct : chronomètre, prochaine étape, progression et notification à chaque arrêt atteint.

### Carte
- Position des amis et des membres de ses groupes, avec l'ancienneté de chaque position.
- Événements proches dans un rayon réglable de 5 à 200 km.
- **Mode fantôme** pour ne plus partager sa position ; activé depuis la carte, il efface aussi la dernière position envoyée.

### Groupes et chat
- Groupes publics, ou privés avec un code d'invitation à partager.
- Chat en temps réel : texte, photos et messages vocaux.
- Onglets Membres et Événements du groupe.

### Forum
- Publications avec texte, photo ou vidéo, et tags.
- Mentions J'aime, commentaires, signalement, recherche, tri et filtre par tag.

### Amis, profil et réglages
- Recherche de membres, demandes d'ami, liste triée par activité ou par ordre alphabétique.
- Profil avec photo, bio, voiture et statistiques.
- Réglages : thème, mode fantôme, rayon, notifications, kilomètres ou miles.

### Administration
- Compteurs, liste des membres avec bannissement, file des signalements, gestion des contenus masqués ou épinglés.

### Hors ligne et notifications
- Les données déjà chargées restent consultables sans réseau, et les modifications partent au retour de la connexion.
- Rappels 1 h et 15 min avant un événement rejoint ; notifications de message, de demande d'ami et d'étape atteinte.

## 3. Interfaces

Captures prises sur un émulateur Android avec les données de démonstration.

### 3.1 Connexion et inscription

<table>
  <tr>
    <td width="33%" valign="top">
      <img src="docs/screenshots/connexion.jpg" alt="Connexion" width="260"><br>
      <b>Connexion</b><br>
      Adresse e-mail et mot de passe. En cas d'erreur de saisie, un message s'affiche sous le champ concerné. Deux boutons ouvrent directement un compte de démonstration, membre ou administrateur.
    </td>
    <td width="33%" valign="top">
      <img src="docs/screenshots/inscription.jpg" alt="Inscription" width="260"><br>
      <b>Inscription</b><br>
      Nom d'utilisateur, nom affiché, e-mail et mot de passe à confirmer. Les règles de saisie sont indiquées sous chaque champ. La voiture est facultative.
    </td>
  </tr>
</table>

### 3.2 Événements

<table>
  <tr>
    <td width="33%" valign="top">
      <img src="docs/screenshots/accueil.jpg" alt="Accueil" width="260"><br>
      <b>Accueil</b><br>
      Les prochains événements, avec leur type, la date, le lieu, la distance et une barre de remplissage. La recherche et les tris sont en haut.
    </td>
    <td width="33%" valign="top">
      <img src="docs/screenshots/filtres.jpg" alt="Filtres" width="260"><br>
      <b>Filtres</b><br>
      Type, visibilité, période et rayon autour de soi. Le panneau s'ouvre par-dessus la liste.
    </td>
    <td width="33%" valign="top">
      <img src="docs/screenshots/detail-sortie.jpg" alt="Fiche d'une sortie" width="260"><br>
      <b>Fiche d'une sortie</b><br>
      Carte du parcours, compte à rebours jusqu'au départ, raccourcis Itinéraire, Partager et Agenda, bouton d'inscription.
    </td>
  </tr>
</table>

<table>
  <tr>
    <td width="33%" valign="top">
      <img src="docs/screenshots/detail-parcours.jpg" alt="Parcours et participants" width="260"><br>
      <b>Parcours et participants</b><br>
      Distance, durée estimée et liste des étapes : pause, arrêt photo, regroupement. Plus bas, la description et les inscrits.
    </td>
    <td width="33%" valign="top">
      <img src="docs/screenshots/creation-type.jpg" alt="Création : type" width="260"><br>
      <b>Création : type</b><br>
      Première étape de l'assistant : sortie ou car meet. Les segments rouges montrent l'avancement.
    </td>
    <td width="33%" valign="top">
      <img src="docs/screenshots/creation-itineraire.jpg" alt="Création : itinéraire" width="260"><br>
      <b>Création : itinéraire</b><br>
      Un appui long sur la carte place le départ, les arrêts et l'arrivée. Le tracé suit les routes.
    </td>
  </tr>
</table>

<table>
  <tr>
    <td width="33%" valign="top">
      <img src="docs/screenshots/creation-recapitulatif.jpg" alt="Création : récapitulatif" width="260"><br>
      <b>Création : récapitulatif</b><br>
      Choix de la capacité et résumé complet avant la publication, avec la distance et la durée calculées.
    </td>
    <td width="33%" valign="top">
      <img src="docs/screenshots/sortie-en-direct.jpg" alt="Sortie en direct" width="260"><br>
      <b>Sortie en direct</b><br>
      Position sur le parcours, chronomètre, prochaine étape avec sa distance, et barre de progression des étapes.
    </td>
  </tr>
</table>

La sortie suivie déclenche aussi une notification à chaque étape atteinte.

### 3.3 Carte, groupes et chat

<table>
  <tr>
    <td width="33%" valign="top">
      <img src="docs/screenshots/carte.jpg" alt="Carte" width="260"><br>
      <b>Carte</b><br>
      Ma position au centre, les amis avec leur initiale. Le panneau du bas compte les amis et membres de ses groupes, y compris hors du cadre, et les événements dans le rayon.
    </td>
    <td width="33%" valign="top">
      <img src="docs/screenshots/groupes.jpg" alt="Groupes" width="260"><br>
      <b>Groupes</b><br>
      Mes groupes, puis les groupes publics à découvrir. Un cadenas signale un groupe privé, accessible par code.
    </td>
    <td width="33%" valign="top">
      <img src="docs/screenshots/chat-groupe.jpg" alt="Chat de groupe" width="260"><br>
      <b>Chat de groupe</b><br>
      Messages en temps réel, photo à gauche du champ et message vocal à droite. Le code d'invitation se copie ou se partage.
    </td>
  </tr>
</table>

### 3.4 Forum

<table>
  <tr>
    <td width="33%" valign="top">
      <img src="docs/screenshots/forum.jpg" alt="Fil du forum" width="260"><br>
      <b>Fil du forum</b><br>
      Tri Récents ou Populaires, filtre par tag et recherche. Une publication épinglée reste en tête.
    </td>
    <td width="33%" valign="top">
      <img src="docs/screenshots/publication.jpg" alt="Publication" width="260"><br>
      <b>Publication</b><br>
      Texte complet, tags, mentions J'aime et commentaires.
    </td>
    <td width="33%" valign="top">
      <img src="docs/screenshots/nouveau-post.jpg" alt="Nouvelle publication" width="260"><br>
      <b>Nouvelle publication</b><br>
      Texte de 1 000 caractères au plus, tags et un média : photo ou vidéo, depuis la caméra ou la galerie.
    </td>
  </tr>
</table>

### 3.5 Profil, amis et réglages

<table>
  <tr>
    <td width="33%" valign="top">
      <img src="docs/screenshots/profil.jpg" alt="Profil" width="260"><br>
      <b>Profil</b><br>
      Bio, statistiques et fiche de la voiture, puis l'accès aux amis et aux paramètres.
    </td>
    <td width="33%" valign="top">
      <img src="docs/screenshots/amis.jpg" alt="Amis" width="260"><br>
      <b>Amis</b><br>
      Trois onglets : amis, demandes et recherche. La dernière activité est indiquée à droite.
    </td>
    <td width="33%" valign="top">
      <img src="docs/screenshots/reglages.jpg" alt="Réglages" width="260"><br>
      <b>Réglages</b><br>
      Thème, mode fantôme, rayon par défaut, notifications et unités.
    </td>
  </tr>
</table>

<table>
  <tr>
    <td width="33%" valign="top">
      <img src="docs/screenshots/synchronisation.jpg" alt="Synchronisation" width="260"><br>
      <b>Synchronisation</b><br>
      En bas du profil : état, date de la dernière synchronisation et bouton pour la lancer.
    </td>
    <td width="33%" valign="top">
      <img src="docs/screenshots/theme-clair.jpg" alt="Thème clair" width="260"><br>
      <b>Thème clair</b><br>
      La même fiche de sortie avec le thème clair, activé dans les réglages.
    </td>
  </tr>
</table>

### 3.6 Administration

<table>
  <tr>
    <td width="33%" valign="top">
      <img src="docs/screenshots/administration.jpg" alt="Espace administrateur" width="260"><br>
      <b>Espace administrateur</b><br>
      Compteurs en haut, puis trois onglets : signalements, membres et contenus. La liste des membres se cherche, se filtre et se trie, et permet de bannir.
    </td>
  </tr>
</table>

## 4. Conformité au barème

Chaque exigence est cochée avec sa justification et les fichiers qui permettent de la vérifier.

### 4.1 Fonctionnalités essentielles (100 points)

#### Installation et configuration de l'environnement (5 points)

- [x] **Environnement de développement installé (2 pts).** Projet Android Studio avec Gradle 9.6, Kotlin 2.4 et le SDK 37,
  compatible à partir d'Android 8.0. Les versions des bibliothèques sont regroupées dans un catalogue.
  *Voir* [build.gradle.kts](app/build.gradle.kts), [libs.versions.toml](gradle/libs.versions.toml) *et la [section 6](#6-installation-et-lancement).*
- [x] **Arborescence du projet (3 pts).** Le code est rangé par responsabilité (`core`, `data`, `sync`, `service`, `notif`,
  `ui`), et `ui` par fonctionnalité. *Voir la [section 5](#5-architecture-et-choix-techniques).*

#### Interfaces et navigation (20 points)

- [x] **Interfaces structurées, layouts et widgets adaptés (10 pts).** Plus de 60 layouts XML avec ConstraintLayout,
  LinearLayout et CoordinatorLayout ; RecyclerView pour les listes ; champs, puces, cartes, onglets et curseurs
  Material 3. Les états de chargement, vide et erreur sont prévus. *Voir* [res/layout](app/src/main/res/layout) *et la
  [section 3](#3-interfaces).*
- [x] **Navigation fluide et logique (5 pts).** Une activité et 21 écrans dans un graphe de navigation, une barre de
  5 onglets, et des liens internes qui ouvrent le bon écran depuis une notification. Après la connexion, le bouton Retour
  ne ramène pas au formulaire. *Voir* [nav_graph.xml](app/src/main/res/navigation/nav_graph.xml), [MainActivity.kt](app/src/main/java/tn/cruisetunisie/MainActivity.kt).
- [x] **Connexion et inscription fonctionnelles (5 pts).** Firebase Authentication, contrôle de l'e-mail, du mot de passe et
  du nom d'utilisateur, réservé par une transaction pour éviter les doublons. *Voir* [ui/auth](app/src/main/java/tn/cruisetunisie/ui/auth),
  [AuthRepo.kt](app/src/main/java/tn/cruisetunisie/data/repo/AuthRepo.kt), [Validators.kt](app/src/main/java/tn/cruisetunisie/core/Validators.kt).

#### Fonctionnalités principales (25 points)

- [x] **Fonctionnalités de base de la thématique (15 pts).** Sorties et car meets avec assistant de création, sortie en
  direct, groupes et chat, carte des amis, forum, amis, profil et administration.
  *Voir* [ui/events](app/src/main/java/tn/cruisetunisie/ui/events), [ui/sortie](app/src/main/java/tn/cruisetunisie/ui/sortie), [ui/groups](app/src/main/java/tn/cruisetunisie/ui/groups), [ui/chat](app/src/main/java/tn/cruisetunisie/ui/chat),
  [ui/map](app/src/main/java/tn/cruisetunisie/ui/map), [ui/forum](app/src/main/java/tn/cruisetunisie/ui/forum).
- [x] **Utilisateurs avec rôles ou privilèges (5 pts).** Deux rôles globaux et trois rôles de groupe. Les droits sont
  contrôlés dans l'application et par les règles Firestore : personne ne peut se donner le rôle administrateur.
  *Voir* [RolePolicy.kt](app/src/main/java/tn/cruisetunisie/core/RolePolicy.kt), [GroupLogic.kt](app/src/main/java/tn/cruisetunisie/core/GroupLogic.kt), [firestore.rules](firestore.rules).
- [x] **Persistance locale avec SQLite ou fichiers (5 pts).** Base SQLite gérée par Room, avec 11 tables. Les préférences sont
  enregistrées dans un fichier DataStore. *Voir* [AppDatabase.kt](app/src/main/java/tn/cruisetunisie/data/local/AppDatabase.kt), [AppPreferences.kt](app/src/main/java/tn/cruisetunisie/data/local/AppPreferences.kt).

#### Widgets spéciaux (20 points)

- [x] **Timer (10 pts).** `CountDownTimer` pour le compte à rebours avant le départ, et `java.util.Timer` pour le chronomètre
  de la sortie, tous deux mis à jour chaque seconde. *Voir* [EventDetailFragment.kt](app/src/main/java/tn/cruisetunisie/ui/events/detail/EventDetailFragment.kt), [OngoingSortieFragment.kt](app/src/main/java/tn/cruisetunisie/ui/sortie/OngoingSortieFragment.kt).
- [x] **ProgressBar ou équivalent (10 pts).** Indicateurs Material, qui héritent de `ProgressBar`. Avec valeur : envoi d'un
  média, remplissage d'un événement, étapes de la sortie, lecture d'un vocal. Sans valeur : connexion, chargement, calcul
  d'itinéraire, synchronisation. *Voir* [item_event.xml](app/src/main/res/layout/item_event.xml),
  [fragment_ongoing_sortie.xml](app/src/main/res/layout/fragment_ongoing_sortie.xml), [fragment_create_post.xml](app/src/main/res/layout/fragment_create_post.xml).

#### Base de données distante et backend (20 points)

- [x] **Connexion et gestion des données avec Firebase (10 pts).** Firebase Authentication pour les comptes, Cloud Firestore
  pour les données, avec des écouteurs en temps réel. Les règles de sécurité sont couvertes par 149 tests.
  *Voir* [FirestoreDataSource.kt](app/src/main/java/tn/cruisetunisie/data/remote/FirestoreDataSource.kt), [RemoteListeners.kt](app/src/main/java/tn/cruisetunisie/sync/RemoteListeners.kt), [firestore.rules](firestore.rules),
  [firestore-tests](firestore-tests/test).
- [x] **Synchronisation locale et distante (10 pts).** Les écrans lisent Room, que les écouteurs Firestore mettent à jour. Hors
  ligne, les créations (événements, messages, publications), les demandes d'ami et le profil attendent dans une file envoyée
  par WorkManager au retour du réseau, avec nouvelles tentatives. Les inscriptions, les groupes, les mentions J'aime et les
  commentaires passent par le cache hors ligne de Firestore. À la réception, la version la plus récente est gardée. *Voir* [SyncWorker.kt](app/src/main/java/tn/cruisetunisie/sync/SyncWorker.kt), [SyncEngine.kt](app/src/main/java/tn/cruisetunisie/core/SyncEngine.kt),
  [SyncLogic.kt](app/src/main/java/tn/cruisetunisie/core/SyncLogic.kt), [PendingOps.kt](app/src/main/java/tn/cruisetunisie/data/repo/PendingOps.kt).

#### Données utilisateur (10 points)

- [x] **Stockage et récupération des données utilisateur (5 pts).** Profil (nom, bio, photo, voiture) dans Room et Firestore ;
  préférences (thème, mode fantôme, rayon, notifications, unités) dans DataStore. *Voir* [UserRepo.kt](app/src/main/java/tn/cruisetunisie/data/repo/UserRepo.kt),
  [EditProfileFragment.kt](app/src/main/java/tn/cruisetunisie/ui/profile/EditProfileFragment.kt), [SettingsFragment.kt](app/src/main/java/tn/cruisetunisie/ui/settings/SettingsFragment.kt).
- [x] **Présentation organisée des données (5 pts).** Les listes principales se trient et se filtrent, comme le résume le tableau.
  *Voir* [EventFilter.kt](app/src/main/java/tn/cruisetunisie/core/EventFilter.kt), [ForumLogic.kt](app/src/main/java/tn/cruisetunisie/core/ForumLogic.kt),
  [FriendSorting.kt](app/src/main/java/tn/cruisetunisie/core/FriendSorting.kt), [AdminLogic.kt](app/src/main/java/tn/cruisetunisie/core/AdminLogic.kt).

  | Écran | Tri | Filtres |
  |---|---|---|
  | Événements | Date, distance, popularité | Type, visibilité, période, rayon, recherche |
  | Forum | Récents, populaires | Tag, recherche |
  | Amis | Activité récente, A–Z | Nom |
  | Membres (administration) | Nom, plus récents | Bannis, administrateurs, recherche |

### 4.2 Fonctionnalités avancées (bonus, 20 points)

- [x] **Localisation GPS (5 pts).** Carte avec sa position, ses amis et les événements proches ; distance jusqu'à chaque
  événement ; arrêt d'une sortie validé à moins de 300 m. *Voir* [LocationTracker.kt](app/src/main/java/tn/cruisetunisie/data/location/LocationTracker.kt),
  [MapFragment.kt](app/src/main/java/tn/cruisetunisie/ui/map/MapFragment.kt), [GeoUtils.kt](app/src/main/java/tn/cruisetunisie/core/GeoUtils.kt), [SortieProgress.kt](app/src/main/java/tn/cruisetunisie/core/SortieProgress.kt).
- [x] **Intents implicites (5 pts).** Navigation vers Google Maps ou Waze (`ACTION_VIEW`), appel (`ACTION_DIAL`), SMS
  (`ACTION_SENDTO`), partage (`ACTION_SEND`) et ajout à l'agenda (`ACTION_INSERT`).
  *Voir* [EventIntents.kt](app/src/main/java/tn/cruisetunisie/ui/events/detail/EventIntents.kt), [GroupDetailFragment.kt](app/src/main/java/tn/cruisetunisie/ui/groups/GroupDetailFragment.kt).
- [x] **Multimédia (5 pts).** Photo et vidéo avec la caméra, messages vocaux enregistrés avec `MediaRecorder`, lecture audio et
  vidéo avec Media3 ExoPlayer. *Voir* [CreatePostFragment.kt](app/src/main/java/tn/cruisetunisie/ui/forum/create/CreatePostFragment.kt), [VoiceRecorder.kt](app/src/main/java/tn/cruisetunisie/ui/chat/VoiceRecorder.kt),
  [VoicePlayer.kt](app/src/main/java/tn/cruisetunisie/ui/chat/VoicePlayer.kt),
  [VideoPlayerHolder.kt](app/src/main/java/tn/cruisetunisie/ui/forum/detail/VideoPlayerHolder.kt).
- [x] **Notifications (5 pts).** Notifications locales : rappels 1 h et 15 min avant un événement, programmés avec WorkManager ;
  messages, demandes d'ami et étapes atteintes pendant que l'application est active. Un appui ouvre l'écran concerné.
  *Voir* [ReminderWorker.kt](app/src/main/java/tn/cruisetunisie/notif/ReminderWorker.kt), [NotificationRouter.kt](app/src/main/java/tn/cruisetunisie/notif/NotificationRouter.kt), [NotificationHelper.kt](app/src/main/java/tn/cruisetunisie/notif/NotificationHelper.kt).

## 5. Architecture et choix techniques

L'application suit le modèle MVVM. L'interface lit toujours la base locale ; la synchronisation avec Firebase se fait à part.

```mermaid
flowchart LR
    UI["Fragments<br>(vues XML)"] --> VM["ViewModels<br>(StateFlow)"]
    VM --> Repo["Repositories"]
    Repo --> Room[("Room / SQLite")]
    Room -->|Flow| VM
    Repo -->|"hors ligne"| Queue["File d'attente"]
    Queue --> Worker["SyncWorker<br>(WorkManager)"]
    Repo -->|"en ligne"| FS[("Firestore")]
    Worker --> FS
    FS -->|"écouteurs temps réel"| Room
```

```
app/src/main/java/tn/cruisetunisie/
  core/            logique métier (validation, tris, filtres, distances, rôles, synchronisation) et classes communes
  data/local/      Room (tables, DAO) et DataStore
  data/remote/     Firebase, calcul d'itinéraire, envoi des médias
  data/repo/       repositories, entre l'interface et les données
  data/location/   suivi GPS
  data/seed/       données de démonstration
  sync/            envoi des modifications et écouteurs Firestore
  service/         service de premier plan pour la sortie en direct
  notif/           canaux, rappels et ouverture des notifications
  ui/              un paquet par fonctionnalité
```

| Besoin | Choix | Raison |
|---|---|---|
| Interface | Vues XML, Material 3, ViewBinding | Layouts visibles dans l'éditeur d'Android Studio |
| Navigation | Navigation Component, une seule activité | Tous les écrans dans un seul graphe |
| Données locales | Room et DataStore | SQLite avec requêtes vérifiées à la compilation |
| Données distantes | Firebase Authentication et Firestore | Temps réel et offre gratuite, sans serveur à gérer |
| Carte | osmdroid (OpenStreetMap) | Aucune clé d'API |
| Itinéraire | OSRM | Service public ; lignes droites s'il ne répond pas |
| Photos et vidéos | Cloudinary | Firebase Storage demande une offre payante |
| Tâches de fond | WorkManager | Attend le réseau et survit à la fermeture de l'application |

Autres documents : [spécification](docs/SPEC.md), [journal de développement](docs/PROGRESS.md),
[charte graphique](docs/DESIGN.md).

## 6. Installation et lancement

Il y a deux façons d'essayer l'application : installer l'APK déjà prêt, ou compiler le projet.

| | [Installer l'APK](#61-installer-lapk) | [Compiler le projet](#62-compiler-le-projet) |
|---|---|---|
| Pour | Tester l'application rapidement | Lire, modifier et lancer le code |
| Matériel | Téléphone ou émulateur sous Android 8.0 ou plus | Ordinateur avec Android Studio |
| Données | Base Firebase du projet, partagée entre les utilisateurs | Mode local par défaut, Firebase en option |

### 6.1 Installer l'APK

**[Télécharger CruiseTunisie.apk](https://github.com/lajiliali2077-bit/CruiseTunisie/releases/latest/download/CruiseTunisie.apk)**
(environ 20 Mo), ou passer par la page
[Releases](https://github.com/lajiliali2077-bit/CruiseTunisie/releases/latest).

**Sur un téléphone**

1. Ouvrir le lien depuis le téléphone, puis le fichier téléchargé.
2. Android demande d'autoriser l'installation depuis cette source (navigateur ou gestionnaire de fichiers) : accepter,
   puis revenir en arrière et appuyer sur **Installer**.
3. Si Google Play Protect affiche un avertissement, c'est parce que l'application ne vient pas du Play Store. Choisir
   d'installer quand même.

**Sur un émulateur**

Dans Android Studio, ouvrir le *Device Manager*. Si la liste est vide, créer un appareil virtuel avec une image système
« Google Play » ou « Google APIs ». Le démarrer, puis faire glisser le fichier APK sur sa fenêtre.

Une connexion Internet est nécessaire pour la première connexion et pour la carte.

### 6.2 Compiler le projet

**Prérequis**

- [Android Studio](https://developer.android.com/studio) 2026.2.2 ou plus récent (le projet a été réalisé avec la 2026.2.3).
- [Git](https://git-scm.com/downloads). Sans Git, choisir **Code > Download ZIP** sur GitHub et extraire l'archive.
- Une connexion Internet et quelques gigaoctets libres : Gradle et les bibliothèques sont téléchargés au premier lancement,
  ce qui prend une dizaine de minutes.
- Un émulateur ou un téléphone avec le débogage USB activé, sous Android 8.0 ou plus. Les services Google Play sont
  nécessaires pour la localisation.

**Avec Android Studio**

1. Cloner le dépôt :

   ```
   git clone https://github.com/lajiliali2077-bit/CruiseTunisie.git
   ```

2. Dans Android Studio, choisir **File > Open** et sélectionner le dossier `CruiseTunisie`.
3. Attendre la fin de la synchronisation Gradle. Si Android Studio propose d'installer le SDK 37, accepter.
4. Choisir l'appareil dans la barre d'outils et cliquer sur **Run**.

Le projet se compile sans aucune configuration. Il démarre alors en **mode local** : les données restent sur l'appareil et
sont effacées à la déconnexion, y compris un compte créé avec **Créer un compte**. Pour essayer ce mode, utiliser les comptes
de démonstration, qui reçoivent des données d'exemple.

**En ligne de commande**

Ouvrir d'abord le projet une fois dans Android Studio, qui configure le SDK. Il faut aussi un JDK 17 ou plus récent. Celui
d'Android Studio convient ; l'indiquer dans le terminal :

| Système | Commande |
|---|---|
| Windows (PowerShell) | `$env:JAVA_HOME = "C:\Program Files\Android\Android Studio\jbr"` |
| macOS | `export JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home"` |
| Linux | `export JAVA_HOME=/dossier/android-studio/jbr` |

Puis, depuis la racine du dépôt :

| Système | Installer sur l'appareil connecté |
|---|---|
| Windows | `.\gradlew.bat installDebug` |
| macOS, Linux | `./gradlew installDebug` |

L'APK compilé se trouve dans `app/build/outputs/apk/debug/app-debug.apk`.

### 6.3 Activer Firebase (facultatif)

Pour synchroniser un projet compilé entre plusieurs appareils, il faut un projet Firebase. Le fichier de configuration n'est
pas versionné ; chacun peut créer le sien gratuitement :

1. Créer un projet dans la [console Firebase](https://console.firebase.google.com/).
2. Y ajouter une application Android avec le nom de package `tn.cruisetunisie`, télécharger `google-services.json` et le
   placer dans le dossier `app/`.
3. Dans **Authentication**, activer la méthode **Adresse e-mail/Mot de passe**.
4. Dans **Firestore Database**, créer la base de données `(default)`.
5. Depuis la racine du dépôt, envoyer les règles et les index avec l'outil
   [Firebase CLI](https://firebase.google.com/docs/cli) :

   ```
   firebase login
   firebase deploy --only firestore --project IDENTIFIANT_DU_PROJET
   ```

   Attendre ensuite que les index soient activés dans **Firestore Database > Index** (quelques minutes).

6. Si l'application a déjà servi en mode local, la désinstaller. Recompiler avec **Run**, puis se connecter avec un compte de
   démonstration : les données d'exemple sont créées à la première connexion.

Pour que les photos, vidéos et messages vocaux soient visibles sur les autres appareils, ajouter aussi un compte
[Cloudinary](https://cloudinary.com/) dans `local.properties`, avec un *upload preset* de type *unsigned* :

```
CLOUDINARY_CLOUD_NAME=nom_du_cloud
CLOUDINARY_UPLOAD_PRESET=nom_du_preset
```

### 6.4 Tester l'application

L'écran de connexion propose deux comptes de démonstration, sans mot de passe à saisir :

- **Se connecter en tant que membre** pour l'usage normal ;
- **Se connecter en tant qu'admin** pour l'espace d'administration.

Il est aussi possible de créer son propre compte avec **Créer un compte**. Avec l'APK, les comptes de démonstration et leurs
données sont communs à tous : les modifications sont visibles par les autres.

> **Position :** avec l'APK, si la localisation est acceptée, la position réelle est partagée avec les amis et les membres des
> mêmes groupes, et la dernière reste enregistrée après la déconnexion. Pour l'effacer, activer le **mode fantôme** depuis
> l'onglet **Carte** avant de se déconnecter, ou refuser la localisation.

Un parcours d'essai :

1. **Accueil** : accepter la localisation pour voir les distances, changer le tri, ouvrir **Filtres**.
2. Ouvrir un événement : compte à rebours, parcours, participants, inscription.
3. **Créer une sortie** : placer le départ et l'arrivée par un appui long sur la carte, puis publier.
4. **Carte** : voir les amis et les événements proches. Sur un émulateur, la position se règle dans
   *Extended controls > Location*.
5. **Groupes** : ouvrir un groupe et envoyer un message, une photo ou un vocal.
6. **Forum** : publier, aimer et commenter.
7. **Profil > Paramètres** : changer le thème. Couper ensuite le réseau pour vérifier que les données restent consultables.
8. Rétablir le réseau, se déconnecter, revenir en **admin** et ouvrir **Profil > Administration**.

### 6.5 En cas de problème

| Problème | Solution |
|---|---|
| « Application non installée » ou `INSTALL_FAILED_UPDATE_INCOMPATIBLE` | Une autre version est déjà installée (l'APK et un projet compilé n'ont pas la même signature). La désinstaller, puis recommencer. |
| « JAVA_HOME is not set » | Définir `JAVA_HOME` comme indiqué en [6.2](#62-compiler-le-projet). |
| PowerShell refuse d'exécuter `firebase` ou `npm` | Utiliser l'Invite de commandes (cmd), ou écrire `firebase.cmd` et `npm.cmd`. |
| « SDK location not found » | Ouvrir le projet une fois dans Android Studio, ou définir `ANDROID_HOME`. |
| Le plugin Android demande une version plus récente d'Android Studio | Mettre à jour Android Studio. |
| « Distance inconnue » sur l'accueil | Autoriser la localisation, ouvrir l'onglet **Carte** quelques secondes, puis revenir sur **Accueil**. Sur un émulateur, définir d'abord une position en Tunisie dans *Extended controls > Location*. |

## 7. Tests

| Contrôle | Contenu | Commande |
|---|---|---|
| Tests unitaires | 257 tests de la logique métier | `./gradlew testDebugUnitTest` |
| Règles Firestore | 149 tests par rôle et par collection | voir ci-dessous |
| Analyse statique | Lint ; un texte écrit en dur dans un layout est une erreur | `./gradlew lintDebug` |

Sous Windows, remplacer `./gradlew` par `.\gradlew.bat`. Les prérequis sont ceux de la
[compilation en ligne de commande](#62-compiler-le-projet).

Les règles se testent sur l'émulateur Firestore. Il faut Node.js 22 ou plus récent, `firebase-tools`
(`npm install -g firebase-tools`) et Java 25 : celui d'Android Studio convient, avec `JAVA_HOME` défini comme en 6.2 et, sous
macOS ou Linux, `$JAVA_HOME/bin` ajouté au `PATH`. Depuis la racine du dépôt :

```
npm --prefix firestore-tests install
firebase emulators:exec --only firestore --project demo-cruise "npm --prefix firestore-tests test"
```

## 8. Limites connues

- Le salon vocal et la musique synchronisée ne sont pas réalisés : l'écran affiche « Bientôt disponible ».
- Un événement publié ne peut pas être modifié, seulement annulé.
- Il n'y a pas de notifications envoyées par un serveur : application fermée, les messages et demandes d'ami ne sont pas notifiés.
- En mode local, sans Firebase, le mot de passe n'est pas vérifié. Ce mode sert seulement à essayer l'application.
- Pendant une sortie publique, la carte en direct ne montre que les participants amis ou membres d'un même groupe.
- Le code d'un groupe privé est vérifié dans l'application, pas par les règles Firestore.
- Les compteurs (J'aime, commentaires, membres) sont mis à jour par l'application ; les règles limitent seulement
  l'écart à 1.
- Les événements terminés ne sont pas synchronisés sur un nouveau téléphone.
- Une écriture hors ligne qui échoue 5 fois est abandonnée.
- Sans clés Cloudinary, les photos, vidéos et messages vocaux restent sur le téléphone qui les a créés.

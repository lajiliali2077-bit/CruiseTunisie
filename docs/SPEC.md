# SPEC — Cruise Tunisie

## 1. Produit
App Android communautaire pour passionnés d'automobile en Tunisie :
- **Sortie (cruise session)** : balade en convoi, itinéraire planifié + étapes intermédiaires (repos, photo, mini-meet).
- **Car meet** : rencontre STRICTEMENT stationnaire (un seul lieu).
Chaque publication d'événement porte exactement un tag : `SORTIE` ou `CAR_MEET`.
Groupes cruise (type Discord/Messenger), localisation des amis et membres de groupes (type Snap Map), forum communautaire.
Langue de l'UI : français (toutes les chaînes dans `strings.xml`). Code et identifiants : anglais.

## 2. Paramètres techniques (décisions figées, modifiables seulement par le propriétaire)
| Sujet | Choix |
|---|---|
| IDE / build | Android Studio, Gradle Kotlin DSL, version catalog `gradle/libs.versions.toml` (versions du template ; ajouter les libs en dernière version stable compatible, descendre d'une version si conflit) |
| Langage / UI | Kotlin, **Views XML** (ConstraintLayout, RecyclerView, Material 3 Components), ViewBinding |
| Navigation | 1 Activity + Fragments, Navigation Component + Safe Args, BottomNavigationView |
| Archi | MVVM : Fragment → ViewModel (StateFlow `UiState`) → Repository → (Room DAO + Firebase DataSource). DI manuelle via `AppContainer` (pas de Hilt) |
| Async | Coroutines + Flow |
| Local | **Room (SQLite)** via KSP + DataStore Preferences (préférences) |
| Distant | **Firebase** : Auth (email/mot de passe), Cloud Firestore (plan gratuit Spark) |
| Médias | Interface `MediaStorage` : `CloudinaryMediaStorage` (upload non signé, clés dans `local.properties` → BuildConfig) sinon `LocalMediaStorage` (fichier local + URI) ; Firebase Storage exige le plan payant Blaze → non utilisé par défaut |
| Carte | **osmdroid** (OpenStreetMap, aucune clé). `Configuration.getInstance().userAgentValue = BuildConfig.APPLICATION_ID` |
| Itinéraire | OSRM public `https://router.project-osrm.org/route/v1/driving/...` (polyline encodée, calculée UNE fois à la création et stockée) ; repli : segments droits |
| Localisation | Play Services FusedLocationProviderClient ; Foreground Service pendant une sortie en cours |
| Images / vidéo | Coil ; Media3 ExoPlayer ; caméra via `ActivityResultContracts.TakePicture` / `CaptureVideo` ; audio via `MediaRecorder` |
| Tâches de fond | WorkManager (sync, rappels) |
| Tests | JUnit4 + kotlinx-coroutines-test + fakes (pas de Mockito sauf besoin) |
| SDK | minSdk 26, target/compile = ceux du template |
| Package | `tn.cruisetunisie` |
| Firebase absent | Si `app/google-services.json` manque : plugin google-services appliqué conditionnellement, `FirebaseAvailability.isConfigured = false`, l'app fonctionne en mode local (Room seul) + entrée A_FAIRE. Le build ne doit JAMAIS casser pour ça |
| google-services.json | Ignoré par git par défaut (le propriétaire peut le committer si dépôt privé) |
| Thème | Sombre par défaut, ambiance automobile nocturne : noir/anthracite, accent rouge (#E10600), texte clair ; mode clair dispo dans les préférences |

## 3. Arborescence cible (`app/src/main/java/tn/cruisetunisie/`)
```
CruiseApp.kt            AppContainer.kt        MainActivity.kt
core/      UiState, Result, extensions, BaseFragment, GenericListAdapter, DateFormats, Validators, PolylineCodec, GeoUtils
data/local/   AppDatabase, entities/, dao/, PendingOpEntity, Converters
data/remote/  FirebaseAvailability, FirestoreDataSource, AuthDataSource, OsrmApi (HttpURLConnection, pas de Retrofit), media/
data/repo/    AuthRepo, UserRepo, FriendRepo, GroupRepo, ChatRepo, EventRepo, LocationRepo, ForumRepo, AdminRepo
sync/      SyncManager, SyncWorker, RemoteListeners
location/  LocationTracker, CruiseForegroundService
notif/     NotificationHelper (channels), ReminderWorker
ui/        auth/ home/ events/ eventdetail/ eventcreate/ cruise/(sortie en cours) map/ groups/ chat/ forum/ post/ profile/ friends/ settings/ admin/
```
`docs/` : SPEC.md, PROGRESS.md, student_notes.md, A_FAIRE_PAR_MOI.md. Racine : `firestore.rules`, `firestore.indexes.json`, `README.md`.

## 4. Modèle de données
### Firestore
- `users/{uid}` : username (unique, minuscule), displayName, email, role (`MEMBER`|`ADMIN`), banned, bio, car{brand, model, year, color, photoUrl}, avatarUrl, createdAt, updatedAt
- `usernames/{username}` : uid (garantit l'unicité)
- `friendships/{a_b}` (uids triés) : users[2], requesterId, status (`PENDING`|`ACCEPTED`), updatedAt
- `groups/{gid}` : name, description, coverUrl, ownerId, isPublic, inviteCode (6 car.), memberIds[], memberCount, updatedAt
- `groups/{gid}/members/{uid}` : role (`OWNER`|`MODERATOR`|`MEMBER`), joinedAt
- `groups/{gid}/messages/{mid}` : senderId, senderName, text?, audioUrl?, imageUrl?, createdAt
- `events/{eid}` : type (`SORTIE`|`CAR_MEET`), title, description, organizerId, organizerName, organizerPhone?, visibility (`PUBLIC`|`GROUPS`), groupIds[], startAt, endAt?, meetingPoint{lat,lng,label}, waypoints[{lat,lng,label,kind:`REPOS`|`PHOTO`|`MEET`}] (vide pour CAR_MEET), destination? (null pour CAR_MEET), routePolyline?, distanceKm?, durationMin?, capacity, participantIds[], status (`PLANNED`|`ONGOING`|`DONE`|`CANCELLED`), updatedAt
- `locations/{uid}` : lat, lng, speedKmh?, updatedAt, audience[] (uids des amis ∪ membres de mes groupes, recalculé à chaque changement)
- `posts/{pid}` : authorId, authorName, text, mediaUrl?, mediaType (`IMAGE`|`VIDEO`|null), tags[], likeCount, commentCount, pinned, hidden, createdAt, updatedAt ; sous-collections `comments/{cid}`, `likes/{uid}`
- `reports/{rid}` : targetType, targetId, reporterId, reason, status, createdAt
### Règles (`firestore.rules`) — à écrire avec soin
Lecture/écriture authentifiées ; un utilisateur n'écrit que son propre profil et ne peut PAS s'attribuer `role: ADMIN`
(seul le compte démo admin, par email, est admin) ; `locations` lisible si `request.auth.uid in resource.data.audience` ;
messages lisibles/écrits par les membres du groupe ; événements `GROUPS` lisibles par les membres d'un des groupes ;
admin peut masquer/supprimer posts, événements, bannir. Privilégier des requêtes SANS index composite (filtrer/trier côté client) ;
sinon déclarer dans `firestore.indexes.json` + entrée A_FAIRE. Déploiement : `firebase deploy --only firestore` si la CLI est connectée,
sinon entrée A_FAIRE « coller firestore.rules dans la console ».
### Room
Entités miroirs (User, Friendship, Group, GroupMember, Message, Event, Post, Comment, FriendLocation) avec `updatedAt`,
+ `PendingOpEntity`(id, op `CREATE|UPDATE|DELETE`, collection, docId, payloadJson, createdAt, attempts).

## 5. Fonctionnalités
### 5.1 Authentification & rôles
- Splash (logo + ProgressBar indéterminée) → session existante ? Accueil : Connexion.
- Connexion (email, mot de passe, validations, erreurs lisibles), Inscription (username unique, displayName, email, mot de passe ×2, voiture optionnelle).
- Boutons **« Se connecter en tant que membre »** et **« Se connecter en tant qu'admin »** : comptes démo `membre@cruisetunisie.tn` /
  `admin@cruisetunisie.tn`, mot de passe démo `CruiseDemo2026!` (BuildConfig, valeur de test). S'ils n'existent pas : création automatique + profil + données de démo.
- Rôles globaux `MEMBER`/`ADMIN` (menu Admin visible seulement pour ADMIN) ; rôles de groupe `OWNER`/`MODERATOR`/`MEMBER` ; utilisateur `banned` = lecture seule.
- Mode hors-ligne : dernière session conservée (DataStore), données Room affichées.
### 5.2 Groupes cruise
Créer (nom, description, image, public/privé), rejoindre (liste publique avec recherche, ou code d'invitation), quitter, gérer membres
(promouvoir modérateur, exclure), partager le code via intent `ACTION_SEND`. Chat texte temps réel (snapshot listener), messages vocaux
(enregistrement `MediaRecorder` + lecture), photos. Onglets dans un groupe : Chat · Membres · Événements du groupe.
Écran « Salon vocal & musique » : placeholder « Bientôt disponible » (voir §7).
### 5.3 Événements (Sorties & Car meets)
- Liste « Accueil » : cartes avec tag coloré (SORTIE rouge / CAR MEET bleu), date, lieu, distance depuis moi, participants/capacité (ProgressBar horizontale).
  **Tri** : date, distance, popularité. **Filtres** : type, visibilité (publics / mes groupes), période, rayon (km). Recherche texte.
- Création (assistant en étapes) : type → infos → date/heure → lieu(x) sur carte osmdroid (appui long pour poser le point de rendez-vous ;
  pour SORTIE : étapes intermédiaires typées REPOS/PHOTO/MEET + destination, réordonnables) → visibilité (public ou groupes choisis) → capacité.
  SORTIE : calcul itinéraire OSRM avec ProgressBar, aperçu tracé + distance + durée. CAR_MEET : pas d'itinéraire, un seul point (contrôle bloquant).
- Détail : carte avec tracé/étapes, **compte à rebours avant le départ (CountDownTimer)**, participants, Rejoindre/Quitter,
  intents implicites : ouvrir l'itinéraire dans Google Maps/Waze (`geo:`/`google.navigation:`/URL Waze), appeler l'organisateur (`ACTION_DIAL`),
  SMS (`ACTION_SENDTO smsto:`), partager (`ACTION_SEND`), ajouter à l'agenda (`ACTION_INSERT` CalendarContract).
- **Sortie en cours** (organisateur démarre → `ONGOING`) : Foreground Service de localisation, carte des participants en direct,
  **chronomètre de session (Timer, tick 1 s)**, **ProgressBar de progression** (étapes atteintes / total, détection à < 300 m),
  notification à l'arrivée à chaque étape, bouton terminer.
- Admin : peut annuler/masquer tout événement.
### 5.4 Carte & localisation (type Snap Map)
Carte osmdroid centrée sur moi : amis + membres de mes groupes (même non amis) avec avatar, nom, « il y a X min » ; marqueurs des
événements proches (rayon réglable). **Mode fantôme** (préférence) : arrête le partage. Mise à jour position toutes les 60 s quand l'app est
au premier plan (Timer/handler) et toutes les 10 s pendant une sortie en cours. Permissions runtime avec écrans d'explication et gestion du refus.
### 5.5 Amis & profil
Recherche par username, demandes d'ami (envoyer, accepter, refuser), liste d'amis triée (en ligne récemment / alphabétique).
Profil : avatar (caméra ou galerie), bio, voiture (marque, modèle, année, couleur, photo), statistiques (sorties rejointes, posts).
Préférences (DataStore) : thème, mode fantôme, rayon par défaut, notifications on/off, unités.
### 5.6 Forum communautaire
Fil de posts (texte + photo/vidéo depuis caméra ou galerie, tags : #sortie #carmeet #photo #mécanique #annonce),
like, commentaires, signalement. **Tri** : récent / populaire ; **filtre** par tag ; recherche. Upload avec **ProgressBar déterminée**.
Lecture vidéo Media3. Admin : épingler, masquer, supprimer, traiter les signalements.
### 5.7 Administration
Tableau de bord ADMIN : compteurs (utilisateurs, événements à venir, posts, signalements ouverts), liste utilisateurs (bannir/débannir),
file des signalements, modération posts/événements.
### 5.8 Synchronisation locale ↔ distante
Room = source de vérité de l'UI (offline-first). Écriture : Room immédiat + `PendingOp` → `SyncWorker` (WorkManager, contrainte réseau,
backoff) pousse vers Firestore. Lecture : snapshot listeners → upsert Room. Conflits : last-write-wins sur `updatedAt`.
Indicateur de sync dans le profil (dernière sync, opérations en attente) + bouton « Synchroniser maintenant » avec ProgressBar.
### 5.9 Notifications
Canaux : rappels, messages, sorties. Rappels locaux 1 h et 15 min avant un événement rejoint (WorkManager), nouveau message de groupe /
nouvelle demande d'ami (listener actif), arrivée à une étape. Permission `POST_NOTIFICATIONS` (API 33+). Tap → deep link vers l'écran concerné.
### 5.10 Données de démo (seed)
Au premier login démo : 3 groupes (ex. « Night Cruisers Tunis », « Sahel Drivers », « JDM Tunisie »), 6 événements réalistes
(Sidi Bou Saïd, Hammamet, Tabarka–Aïn Draham, Bizerte, Kélibia, Zaghouan ; coordonnées réelles), 8 posts, quelques positions d'amis fictifs
autour de Tunis. Idempotent (ne pas dupliquer).

## 6. Barème → implémentation (checklist à cocher dans student_notes §4)
| Critère (pts) | Preuve à livrer |
|---|---|
| Env. installé (2) | Projet Android Studio fonctionnel, README « comment lancer » |
| Arborescence & navigation projet (3) | Packages §3, nav_graph.xml lisible |
| Interfaces, layouts, widgets (10) | Écrans §5 en XML Material, ConstraintLayout, RecyclerView, états vide/erreur/chargement |
| Navigation fluide (5) | Bottom nav (Accueil, Carte, Groupes, Forum, Profil), Safe Args, back stack correct, deep links notifs |
| Connexion/inscription (5) | §5.1 |
| Fonctionnalités thématiques (15) | §5.2 à §5.6 |
| Rôles/privilèges (5) | ADMIN/MEMBER + rôles de groupe + banni |
| Persistance locale SQLite (5) | Room + DataStore |
| Timer (10) | CountDownTimer départ, chronomètre sortie, rafraîchissement GPS périodique |
| ProgressBar (10) | Splash, upload média, capacité, progression itinéraire, calcul OSRM, sync |
| Firebase (10) | Auth + Firestore + règles |
| Sync locale/distante (10) | §5.8 |
| Stockage données utilisateur (5) | Profil + préférences |
| Données triées/filtrées (5) | Listes événements, forum, amis, admin |
| Bonus GPS (5) | §5.4 + distance/proximité |
| Bonus intents implicites (5) | §5.3 + partage code groupe |
| Bonus multimédia (5) | Caméra photo/vidéo, audio vocal, lecture vidéo |
| Bonus notifications (5) | §5.9 |

## 7. Salon vocal + musique synchronisée (NE PAS implémenter sans accord)
Créer une entrée A_FAIRE (priorité moyenne) avec ce choix pour le propriétaire :
A) Salon vocal (SDK Agora ou LiveKit, compte + App ID requis) + musique synchronisée ;
B) Musique synchronisée seule, gratuite : l'hôte choisit une piste (URL audio), Firestore stocke `{trackUrl, startedAtServerTime, paused, positionMs}`,
chaque client calcule la position et fait `seekTo` avec ExoPlayer, recalage toutes les 10 s ;
C) Rien (placeholder conservé).
Joindre une estimation de complexité pour chaque option. Implémenter uniquement l'option cochée, après tout le reste.

## 8. Phases (Phase 0 génère `docs/PROGRESS.md` : une case par tâche, numérotées N.x)
0. **Bootstrap** : vérifier `java -version`/gradlew, structure template, `.gitignore`, catalogue de versions + dépendances §2,
   créer docs (PROGRESS, student_notes squelette §9, A_FAIRE_PAR_MOI), vérifier `google-services.json`, `local.properties` (clés Cloudinary),
   `firebase --version`, `adb devices` ; noter les résultats dans Reprise. Premier build vert. Commit.
1. **Fondations** : thème, MainActivity + nav_graph + bottom nav, AppContainer, Room (toutes entités + PendingOp), DataStore, core/, FirebaseAvailability,
   SyncManager/SyncWorker squelette, NotificationHelper (canaux), tests Validators/PolylineCodec/GeoUtils.
2. **Auth & rôles** §5.1 + seed §5.10 + `firestore.rules` v1.
3. **Profil, amis, préférences** §5.5.
4. **Groupes & chat** §5.2.
5. **Événements** : liste/tri/filtres, création (OSRM), détail (CountDownTimer, intents) §5.3.
6. **Carte & localisation** §5.4 + **Sortie en cours** (service, chrono, progression).
7. **Forum** §5.6 + médias.
8. **Admin** §5.7 + finalisation `firestore.rules` + déploiement ou A_FAIRE.
9. **Sync & notifications** : durcissement §5.8, rappels/notifications §5.9, tests de sync (fakes).
10. **Finition** : états vides/erreurs, accessibilité (contentDescription), icône d'app, lint propre, README, student_notes complet,
    revue finale par UN sous-agent (barème §6 vs code) → corriger, `assembleDebug` final, copier l'APK dans `release/CruiseTunisie-debug.apk` (ignoré par git).
11. **§7** : entrée A_FAIRE ; implémenter l'option seulement si cochée.

## 9. Contenu obligatoire de `docs/student_notes.md` (en français, pour un étudiant ; clair, concret, sans jargon inutile)
1. Vue d'ensemble et lancement (prérequis, ouvrir dans Android Studio, lancer sur émulateur, comptes démo)
2. Arborescence expliquée (rôle de chaque package/fichier clé)
3. Architecture (schéma ASCII MVVM + sync), parcours d'une donnée de l'écran à Firestore et retour
4. Barème → où c'est dans le code (fichier, écran, comment le démontrer) — checklist cochée
5. Journal des décisions (date | décision | alternatives | raison)
6. Concepts Android expliqués simplement (Activity/Fragment, cycle de vie, Navigation, RecyclerView, ViewModel/StateFlow, coroutines,
   Room/SQLite, Firestore/listeners, règles de sécurité, permissions runtime, intents implicites, Foreground Service, WorkManager, notifications, Timer/CountDownTimer, ProgressBar)
7. Scénario de démonstration de 5 minutes pour la soutenance (pas à pas)
8. Questions probables du jury + réponses
9. Limites connues et pistes d'amélioration

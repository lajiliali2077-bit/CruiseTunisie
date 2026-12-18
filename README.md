# Cruise Tunisie

Application Android communautaire pour les passionnés d'automobile en Tunisie : sorties en convoi avec itinéraire et
arrêts, car meets (rassemblements statiques), groupes avec chat texte et vocal, carte des amis en temps réel façon
Snap Map, forum avec photos et vidéos, et espace d'administration. L'application fonctionne hors ligne (Room) et se
synchronise avec Firebase.

## Prérequis

- Android Studio (version récente, compatible AGP 9.5).
- Le JDK fourni avec Android Studio (JBR). Gradle utilise `JAVA_HOME` ; pointe-le vers le JBR d'Android Studio.
- Un émulateur ou un téléphone Android 8.0 (API 26) ou plus récent, avec les services Google Play (localisation).
- Pour les tests des règles Firestore : Node.js et le Firebase CLI (`firebase-tools`), plus un JDK récent sur le PATH
  (le JBR d'Android Studio convient).

## Lancer le projet

1. Ouvrir le dossier du projet dans Android Studio et laisser Gradle se synchroniser.
2. Placer le fichier `google-services.json` du projet Firebase dans `app/` (il n'est pas versionné).
   Sans ce fichier, l'application démarre quand même en mode local (Room uniquement).
3. Compléter `local.properties` (non versionné) avec les clés lues par `app/build.gradle.kts` :
   - `CLOUDINARY_CLOUD_NAME`
   - `CLOUDINARY_UPLOAD_PRESET`

   Si elles sont vides, les médias sont stockés localement sur l'appareil (`LocalMediaStorage`).
4. Choisir la configuration `app` et lancer sur l'émulateur, ou en ligne de commande :
   `./gradlew installDebug` (Git Bash) ou `.\gradlew.bat installDebug` (PowerShell).

## Comptes de démonstration

L'écran de connexion propose deux boutons, « Se connecter en tant que membre » et « Se connecter en tant qu'admin ».
Au premier usage, ils créent le compte, le profil et les données de démonstration (groupes, événements, publications,
positions d'amis fictifs).

| Rôle | E-mail |
|---|---|
| Membre | `membre@cruisetunisie.tn` |
| Administrateur | `admin@cruisetunisie.tn` |

Mot de passe : défini dans `app/build.gradle.kts` (champ BuildConfig `DEMO_PASSWORD`) ; les boutons de démo le
saisissent pour toi.

## Tests

- Tests unitaires (logique métier en Kotlin pur : validation, tri et filtres, géométrie, polyline, synchronisation,
  formats de date) : `./gradlew testDebugUnitTest`
- Règles de sécurité Firestore, sur l'émulateur Firestore (dossier `firestore-tests/`, projet fictif `demo-cruise`) :

  ```
  npm --prefix firestore-tests install
  firebase emulators:exec --only firestore --project demo-cruise "npm --prefix firestore-tests test"
  ```

  firebase-tools 16 demande Java 25 : place le JBR d'Android Studio en premier sur le PATH avant de lancer la commande.
- Analyse statique : `./gradlew lintDebug` (le contrôle `HardcodedText` est une erreur : tous les textes sont dans
  `strings.xml`, en français).

## Structure du projet

```
app/src/main/java/tn/cruisetunisie/
  CruiseApp.kt, AppContainer.kt, MainActivity.kt   point d'entrée, injection de dépendances manuelle, activité unique
  core/            logique métier en Kotlin pur (validation, filtres, tri, géo, polyline, sync, rôles) et briques UI
  data/local/      Room (AppDatabase, entités, DAO, PendingOp) et DataStore (AppPreferences)
  data/remote/     Firebase Auth et Firestore, OSRM, mappers, stockage des médias (Cloudinary ou local)
  data/repo/       dépôts (Auth, User, Friend, Group, Chat, Event, Location, Forum, Admin)
  data/location/   suivi GPS (FusedLocationProviderClient)
  data/seed/       données de démonstration
  data/sync/       état de la synchronisation
  sync/            SyncManager, SyncWorker (WorkManager), RemoteListeners (écouteurs Firestore)
  service/         CruiseForegroundService (sortie en cours)
  notif/           canaux, rappels (ReminderWorker) et routage des notifications
  ui/              un paquet par écran : auth, home, events, sortie, map, groups, chat, forum, profile,
                   friends, settings, admin, common
app/src/main/res/navigation/nav_graph.xml          graphe de navigation (Safe Args, liens profonds)
firestore.rules, firestore.indexes.json            règles de sécurité et index Firestore
firestore-tests/                                   tests des règles sur l'émulateur
docs/                                              SPEC, avancement, notes d'étude, design
```

## Technologies

- Kotlin, vues XML avec ViewBinding, Material 3, ConstraintLayout, RecyclerView
- Architecture MVVM : Fragment, ViewModel (StateFlow), Repository, Room et Firebase ; coroutines et Flow
- Navigation Component avec Safe Args et BottomNavigationView (une seule activité)
- Room (SQLite) avec KSP, DataStore Preferences
- Firebase Authentication et Cloud Firestore (plan gratuit Spark)
- WorkManager (synchronisation, rappels), service de premier plan pour la localisation
- osmdroid (OpenStreetMap), OSRM public pour les itinéraires
- Coil (images), Media3 ExoPlayer (vidéo, audio), MediaRecorder (messages vocaux), Cloudinary (envoi des médias)
- Tests : JUnit 4, kotlinx-coroutines-test, @firebase/rules-unit-testing

## Limites connues

- Le salon vocal et la musique synchronisée (SPEC §7) ne sont pas réalisés : l'écran affiche « Bientôt disponible ».
- Pendant une sortie publique, la carte en direct ne montre que les participants amis ou membres d'un de tes groupes.
- Pas de notifications envoyées par un serveur (FCM) : les notifications de messages arrivent tant que l'application tourne.
- Le code d'invitation d'un groupe privé est vérifié dans l'application, pas par les règles Firestore.
- Les compteurs (likes, commentaires, membres) sont mis à jour par l'application ; les règles limitent seulement l'écart à 1.
- Les événements terminés ne sont pas synchronisés sur un nouveau téléphone.
- Une écriture hors ligne qui échoue 5 fois est abandonnée.
- Sans clés Cloudinary, les photos et vidéos restent sur le téléphone qui les a créées.

# SPEC — Cruise Tunisie

## 1. Product
A community Android app for car enthusiasts in Tunisia:
- **Sortie (cruise session)**: a convoy drive with a planned route and intermediate stops (rest, photo, mini-meet).
- **Car meet**: a STRICTLY stationary gathering (a single place).
Every event post carries exactly one tag: `SORTIE` or `CAR_MEET`.
Cruise groups (like Discord/Messenger groups), live location of friends and group members (like Snap Map), and a
community forum.
UI language: strictly French, everywhere the user can see or hear text. Code and identifiers: English.

## 2. Technical choices (decided; don't re-evaluate; only the owner may change them)
| Topic | Choice |
|---|---|
| IDE / build | Android Studio, Gradle Kotlin DSL, version catalog `gradle/libs.versions.toml` (template versions; add libraries at their newest mature, stable, compatible version) |
| Language / UI | Kotlin, **XML Views** (ConstraintLayout, RecyclerView, Material 3 Components), ViewBinding |
| Navigation | 1 Activity + Fragments, Navigation Component + Safe Args, BottomNavigationView |
| Architecture | MVVM: Fragment → ViewModel (StateFlow `UiState`) → Repository → (Room DAO + Firebase data source). Manual DI through `AppContainer` (no Hilt) |
| Async | Coroutines + Flow |
| Local | **Room (SQLite)** with KSP + DataStore Preferences (preferences) |
| Remote | **Firebase**: Auth (email/password), Cloud Firestore (free Spark plan) |
| Media | `MediaStorage` interface: `CloudinaryMediaStorage` (unsigned upload; `CLOUDINARY_CLOUD_NAME` and `CLOUDINARY_UPLOAD_PRESET` from `local.properties` → BuildConfig), else `LocalMediaStorage` (local file + URI). Firebase Storage requires the paid Blaze plan → not used |
| Map | **osmdroid** (OpenStreetMap, no key). `Configuration.getInstance().userAgentValue = BuildConfig.APPLICATION_ID` |
| Routing | Public OSRM `https://router.project-osrm.org/route/v1/driving/...` (encoded polyline, computed ONCE at creation and stored); fallback: straight segments |
| Location | Play Services FusedLocationProviderClient; Foreground Service during an ongoing sortie |
| Images / video | Coil; Media3 ExoPlayer; camera through `ActivityResultContracts.TakePicture` / `CaptureVideo`; audio through `MediaRecorder` |
| Background work | WorkManager (sync, reminders) |
| Tests | JUnit4 + kotlinx-coroutines-test + fakes (no Mockito unless needed) |
| SDK | minSdk 26, target/compile = the template's |
| Package | `tn.cruisetunisie` |
| Firebase missing | If `app/google-services.json` is missing: apply the google-services plugin conditionally, `FirebaseAvailability.isConfigured = false`, the app runs in local mode (Room only) + OWNER_TODO item. The build must NEVER break because of it |
| google-services.json | Ignored by git |
| Recent-Android rules | The template targets a very recent API: handle edge-to-edge (apply `WindowInsets` padding to every screen's root and to the bottom nav), declare `foregroundServiceType="location"` with `FOREGROUND_SERVICE_LOCATION`, request `POST_NOTIFICATIONS` at runtime |
| Theme | Dark by default, night-drive automotive mood: black/charcoal, red accent (#E10600), light text; light mode available in preferences |

## 3. Target structure (`app/src/main/java/tn/cruisetunisie/`)
```
CruiseApp.kt            AppContainer.kt        MainActivity.kt
core/      UiState, Result, extensions, BaseFragment, GenericListAdapter, DateFormats, Validators, PolylineCodec, GeoUtils
data/local/   AppDatabase, entities/, dao/, PendingOpEntity, Converters
data/remote/  FirebaseAvailability, FirestoreDataSource, AuthDataSource, OsrmApi (HttpURLConnection, no Retrofit), media/
data/repo/    AuthRepo, UserRepo, FriendRepo, GroupRepo, ChatRepo, EventRepo, LocationRepo, ForumRepo, AdminRepo
sync/      SyncManager, SyncWorker, RemoteListeners
location/  LocationTracker, CruiseForegroundService
notif/     NotificationHelper (channels), ReminderWorker
ui/        auth/ home/ events/ eventdetail/ eventcreate/ cruise/(ongoing sortie) map/ groups/ chat/ forum/ post/ profile/ friends/ settings/ admin/
```
`docs/`: SPEC.md, PROGRESS.md, student_notes.md, OWNER_TODO.md. Root: `firestore.rules`, `firestore.indexes.json`,
`firebase.json`, `.firebaserc`, `README.md`.

## 4. Data model
### Firestore
- `users/{uid}`: username (unique, lowercase), displayName, email, role (`MEMBER`|`ADMIN`), banned, bio, car{brand, model, year, color, photoUrl}, avatarUrl, createdAt, updatedAt
- `usernames/{username}`: uid (guarantees uniqueness)
- `friendships/{a_b}` (sorted uids): users[2], requesterId, status (`PENDING`|`ACCEPTED`), updatedAt
- `groups/{gid}`: name, description, coverUrl, ownerId, isPublic, inviteCode (6 chars), memberIds[], memberCount, updatedAt
- `groups/{gid}/members/{uid}`: role (`OWNER`|`MODERATOR`|`MEMBER`), joinedAt
- `groups/{gid}/messages/{mid}`: senderId, senderName, text?, audioUrl?, imageUrl?, createdAt
- `events/{eid}`: type (`SORTIE`|`CAR_MEET`), title, description, organizerId, organizerName, organizerPhone?, visibility (`PUBLIC`|`GROUPS`), groupIds[], startAt, endAt?, meetingPoint{lat,lng,label}, waypoints[{lat,lng,label,kind:`REPOS`|`PHOTO`|`MEET`}] (empty for CAR_MEET), destination? (null for CAR_MEET), routePolyline?, distanceKm?, durationMin?, capacity, participantIds[], status (`PLANNED`|`ONGOING`|`DONE`|`CANCELLED`), updatedAt
- `locations/{uid}`: lat, lng, speedKmh?, updatedAt, audience[] (uids of friends ∪ members of my groups, recomputed on every change)
- `posts/{pid}`: authorId, authorName, text, mediaUrl?, mediaType (`IMAGE`|`VIDEO`|null), tags[], likeCount, commentCount, pinned, hidden, createdAt, updatedAt; subcollections `comments/{cid}`, `likes/{uid}`
- `reports/{rid}`: targetType, targetId, reporterId, reason, status, createdAt
### Security rules (`firestore.rules`) — write them carefully
Authenticated read/write only; a user writes only their own profile and can NOT give themselves `role: ADMIN` (only the
demo admin account, matched by email, is admin); `locations` readable if `request.auth.uid in resource.data.audience`;
messages readable and writable by group members; `GROUPS` events readable by members of one of the groups; admin can
hide/delete posts and events and ban users. Rules are not filters: every query must be constrained exactly as the rules require, or Firestore rejects the whole
query (e.g. `locations` with `audience array-contains myUid`; `GROUPS` events with `groupIds array-contains-any` my
group ids, at most 30 values, plus a separate `visibility == PUBLIC` query). Prefer queries that need NO composite index
(filter/sort client-side);
otherwise declare it in `firestore.indexes.json`. Deploy with `firebase deploy --only firestore`; if that
fails, OWNER_TODO item "paste firestore.rules in the console".
### Room
Mirror entities (User, Friendship, Group, GroupMember, Message, Event, Post, Comment, FriendLocation) with `updatedAt`,
+ `PendingOpEntity`(id, op `CREATE|UPDATE|DELETE`, collection, docId, payloadJson, createdAt, attempts).

## 5. Features
### 5.1 Authentication and roles
- Splash (logo + indeterminate ProgressBar) → existing session? Home : Login.
- Login (email, password, validation, readable errors), Sign-up (unique username, displayName, email, password ×2, optional car).
- Buttons **« Se connecter en tant que membre »** and **« Se connecter en tant qu'admin »**: demo accounts
  `membre@cruisetunisie.tn` / `admin@cruisetunisie.tn`, demo password `CruiseDemo2026!` (BuildConfig, a test value).
  If they don't exist: create them automatically + profile + demo data.
- Global roles `MEMBER`/`ADMIN` (Admin menu visible to ADMIN only); group roles `OWNER`/`MODERATOR`/`MEMBER`; `banned` user = read-only.
- Offline mode: last session kept (DataStore), Room data shown.
### 5.2 Cruise groups
Create (name, description, image, public/private), join (public list with search, or invite code), leave, manage members
(promote to moderator, remove), share the code through an `ACTION_SEND` intent. Real-time text chat (snapshot listener),
voice messages (record with `MediaRecorder` + playback), photos. Tabs inside a group: Chat · Membres · Événements.
Screen « Salon vocal & musique »: placeholder « Bientôt disponible » (see §7).
### 5.3 Events (Sorties and Car meets)
- "Home" list: cards with a colored tag (SORTIE red / CAR MEET blue), date, place, distance from me,
  participants/capacity (horizontal ProgressBar). **Sort**: date, distance, popularity. **Filters**: type, visibility
  (public / my groups), period, radius (km). Text search.
- Creation (step-by-step wizard): type → details → date/time → place(s) on an osmdroid map (long press sets the meeting
  point; for a SORTIE: intermediate stops typed REPOS/PHOTO/MEET + destination, reorderable) → visibility (public or
  selected groups) → capacity. SORTIE: OSRM route computed with a ProgressBar, preview of the path + distance + duration.
  CAR_MEET: no route, a single point (blocking validation).
- Detail: map with path/stops, **countdown to departure (CountDownTimer)**, participants, Join/Leave, implicit intents:
  open the route in Google Maps/Waze (`geo:`/`google.navigation:`/Waze URL), call the organizer (`ACTION_DIAL`), SMS
  (`ACTION_SENDTO smsto:`), share (`ACTION_SEND`), add to calendar (`ACTION_INSERT` CalendarContract).
- **Ongoing sortie** (the organizer starts it → `ONGOING`): location Foreground Service, live map of participants,
  **session stopwatch (Timer, 1 s tick)**, **progress ProgressBar** (stops reached / total, detected at < 300 m),
  notification on reaching each stop, end button.
- Admin: can cancel/hide any event.
### 5.4 Map and location (Snap Map style)
osmdroid map centered on me: friends + members of my groups (even non-friends) with avatar, name, « il y a X min »;
markers for nearby events (adjustable radius). **Ghost mode** (preference): stops sharing. Position update every 60 s
while the app is in the foreground (Timer/handler) and every 10 s during an ongoing sortie. Runtime permissions with
rationale screens and refusal handling.
### 5.5 Friends and profile
Search by username, friend requests (send, accept, decline), friends list sorted (recently active / alphabetical).
Profile: avatar (camera or gallery), bio, car (brand, model, year, color, photo), stats (sorties joined, posts).
Preferences (DataStore): theme, ghost mode, default radius, notifications on/off, units.
### 5.6 Community forum
Feed of posts (text + photo/video from camera or gallery, tags: #sortie #carmeet #photo #mécanique #annonce), like,
comments, report. **Sort**: recent / popular; **filter** by tag; search. Upload with a **determinate ProgressBar**.
Video playback with Media3. Admin: pin, hide, delete, handle reports.
### 5.7 Administration
ADMIN dashboard: counters (users, upcoming events, posts, open reports), user list (ban/unban), report queue,
moderation of posts and events.
### 5.8 Local ↔ remote sync
Room is the UI's source of truth (offline-first). Write: Room immediately + `PendingOp` → `SyncWorker` (WorkManager,
network constraint, backoff) pushes to Firestore. Read: snapshot listeners → upsert into Room. Listen only to what the user can see, with limits (my groups and their
last 100 messages, upcoming events, my friendships, the 100 latest posts), and detach listeners on logout. Conflicts: last-write-wins
on `updatedAt`. Sync indicator in the profile (last sync, pending operations) + « Synchroniser maintenant » button with a
ProgressBar.
### 5.9 Notifications
Channels: reminders, messages, sorties. Local reminders 1 h and 15 min before a joined event (WorkManager), new group
message / new friend request (active listener), stop reached. `POST_NOTIFICATIONS` permission (API 33+). Tap → deep link
to the relevant screen.
### 5.10 Demo data (seed)
On the first demo login: 3 groups (e.g. « Night Cruisers Tunis », « Sahel Drivers », « JDM Tunisie »), 6 realistic
events (Sidi Bou Saïd, Hammamet, Tabarka–Aïn Draham, Bizerte, Kélibia, Zaghouan; real coordinates), 8 posts, a few
positions of fictional friends around Tunis. Idempotent (no duplicates).

## 6. Rubric → implementation (checklist to tick in student_notes §4)
| Criterion (points) | Evidence to deliver |
|---|---|
| Environment installed (2) | Working Android Studio project, README "how to run" |
| Project structure and navigation (3) | Packages §3, readable nav_graph.xml |
| Interfaces, layouts, widgets (10) | §5 screens in Material XML, ConstraintLayout, RecyclerView, empty/error/loading states |
| Smooth navigation (5) | Bottom nav (Accueil, Carte, Groupes, Forum, Profil), Safe Args, correct back stack, notification deep links |
| Login/sign-up (5) | §5.1 |
| Theme features (15) | §5.2 to §5.6 |
| Roles/privileges (5) | ADMIN/MEMBER + group roles + banned |
| Local persistence SQLite (5) | Room + DataStore |
| Timer (10) | Departure CountDownTimer, sortie stopwatch, periodic GPS refresh |
| ProgressBar (10) | Splash, media upload, capacity, route progress, OSRM computation, sync |
| Firebase (10) | Auth + Firestore + rules |
| Local/remote sync (10) | §5.8 |
| User data storage (5) | Profile + preferences |
| Sorted/filtered data (5) | Event, forum, friends and admin lists |
| Bonus GPS (5) | §5.4 + distance/proximity |
| Bonus implicit intents (5) | §5.3 + sharing the group code |
| Bonus multimedia (5) | Photo/video camera, voice audio, video playback |
| Bonus notifications (5) | §5.9 |

## 7. Voice room + synchronized music (DO NOT implement without the owner's approval)
Create an OWNER_TODO item (medium priority) with this choice for the owner:
A) Voice room (Agora or LiveKit SDK, account + App ID required) + synchronized music;
B) Synchronized music only, free: the host picks a track (audio URL), Firestore stores
`{trackUrl, startedAtServerTime, paused, positionMs}`, each client computes the position and calls `seekTo` with
ExoPlayer, resync every 10 s;
C) Nothing (placeholder kept).
Include a complexity estimate for each option. Implement only the option the owner ticks, after everything else.

## 8. Phases (Phase 0 generates `docs/PROGRESS.md`: one checkbox per task, numbered N.x)
`docs/PROGRESS.md` layout: a "Resume" block (≤ 10 lines) at the top, then "Decisions to review"
(one line each: date | decision | reason), then the phases with their tasks.
0. **Bootstrap**: check the shell, `JAVA_HOME`/gradlew, the template structure, `.gitignore`, the version catalog +
   §2 dependencies; create the docs (PROGRESS, student_notes skeleton §9, OWNER_TODO); check
   `app/google-services.json`, the Cloudinary keys in `local.properties`, `firebase projects:list`, `adb devices`;
   record the results in the Resume block. First green build. Commit.
1. **Foundations**: theme, MainActivity + nav_graph + bottom nav, AppContainer, Room (all entities + PendingOp),
   DataStore, core/, FirebaseAvailability, SyncManager/SyncWorker skeleton, NotificationHelper (channels), lint
   `HardcodedText` as an error, tests for Validators/PolylineCodec/GeoUtils.
2. **Auth and roles** §5.1 + seed §5.10 + `firestore.rules` v1 (deployed).
3. **Profile, friends, preferences** §5.5.
4. **Groups and chat** §5.2.
5. **Events**: list/sort/filters, creation (OSRM), detail (CountDownTimer, intents) §5.3.
6. **Map and location** §5.4 + **ongoing sortie** (service, stopwatch, progress).
7. **Forum** §5.6 + media.
8. **Admin** §5.7 + final `firestore.rules` and indexes, tested with the Firestore emulator (a small Node project in
   `firestore-tests/` using `@firebase/rules-unit-testing`, run with `firebase emulators:exec --only firestore "npm test"`;
   cover each role and each collection), then deployed.
9. **Sync and notifications**: hardening §5.8, reminders/notifications §5.9, sync tests (fakes).
10. **Finishing**: empty/error states, accessibility (contentDescription), app icon, clean lint, README, complete
    student_notes, final review (rubric §6 vs the code, required tests, no English text anywhere in the UI) → fix, final `assembleDebug`,
    copy the APK to `release/CruiseTunisie-debug.apk` (ignored by git).
11. **§7**: OWNER_TODO item; implement the option only once ticked.

## 9. Required content of `docs/student_notes.md` (in French, for a student; clear, concrete, no needless jargon)
1. Overview and how to run (prerequisites, open in Android Studio, run on the emulator, demo accounts)
2. Project structure explained (role of each package and key file)
3. Architecture (ASCII diagram of MVVM + sync), the path of a piece of data from the screen to Firestore and back
4. Rubric → where it is in the code (file, screen, how to demonstrate it): ticked checklist
5. Decision entries, with: concept, reason, trade-off, jury question
6. Android concepts explained simply (Activity/Fragment, lifecycle, Navigation, RecyclerView, ViewModel/StateFlow,
   coroutines, Room/SQLite, Firestore/listeners, security rules, runtime permissions, implicit intents, Foreground
   Service, WorkManager, notifications, Timer/CountDownTimer, ProgressBar)
7. A 5-minute demo script for the defense (step by step)
8. Likely jury questions + answers
9. Known limitations and ideas for improvement

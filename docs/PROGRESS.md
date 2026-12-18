# Development log

## Status
Phases 0 to 10 are complete. One feature remains open: the voice room and synchronized music (SPEC §7, see
`docs/TODO.md`).

- **Build check:** `./gradlew assembleDebug testDebugUnitTest lintDebug`
- **Security rules check:** `firebase emulators:exec --only firestore --project demo-cruise "npm --prefix firestore-tests test"`
  (149 tests; firebase-tools 16 needs Java 25, so Android Studio's JBR goes first on the PATH)

## Design decisions

### Build and libraries
- Kotlin Gradle plugin pinned to 2.4.10: the version built into AGP 9.5 is 2.2.0, and Firebase BoM 35 needs 2.4 metadata.
- Java/JVM target 17, required by recent AndroidX and Firebase versions.
- Mature, stable library versions (Room 2.8.4, Navigation 2.10.1, Firebase BoM 35.2.0, Coil 3.6.3, osmdroid 6.1.20).
- `ksp.incremental=false`: incremental KSP broke the build intermittently ("Number of loaded files in snapshots differs").
- JSON payloads use Android's `org.json`, which avoids a serialization plugin. The real library is added for JVM tests
  because `android.jar` only contains stubs.

### Data and synchronization
- Timestamps are epoch milliseconds (`Long`) in both Room and Firestore, so last-write-wins is a simple comparison.
- The groups table is named `cruise_groups`, because `GROUPS` is an SQLite keyword.
- `FirestoreDataSource` is generic (by path), with one mapper per entity. A pending operation stores the Firestore map as
  JSON, so one `SyncWorker` serves every collection.
- The sync queue stops at the first temporary failure to keep the write order, and drops an operation after 5 attempts.
- Group join, leave and creation use one Firestore `WriteBatch` instead of the pending queue: the rules require the
  group, the member document and `users.groupIds` to change together.
- Friend requests are written to Room and directly to Firestore, with the pending queue as a fallback.
- Event listeners only follow events starting from 6 hours ago (200 at most), and the forum follows the 100 latest posts.
  Six composite indexes support these queries.

### Security rules
- `users.groupIds` mirrors group membership, which lets the rules authorize group event queries.
- Banned users cannot write, join a group or reserve a username.
- Moderators can only remove members. They cannot edit the group or change its owner.
- The app creates its own demo data, limited by the rules to documents prefixed `demo_`.

### Location and map
- The position is published every 60 s while the app is in the foreground, and every 10 s by the foreground service
  during a sortie.
- A position not confirmed by the server within 5 s stays in the Firestore cache, and the interface ignores the failure.
- The map opens at zoom 12, so that friends across Greater Tunis are visible at once.

### Interface
- Visual identity in navy blue and red, described in `docs/DESIGN.md`.
- The app language is fixed to French, because Material date and time pickers otherwise follow the phone's language.
- The display font is Saira at 87.5 % width: the "Saira Semi Condensed" family did not load from the font provider.
- Toolbar actions use sentence case, and dialogs have no surface tint (the red tint turned navy into purple).
- Launcher icon: a chamfered red C on navy, with a monochrome layer for themed icons.
- If a group or chat list fails to load, the message asks the user to reopen the screen.

### Features
- The organizer is the first participant and counts in the event capacity.
- An optional organizer phone number, entered when creating the event, enables the Call and SMS buttons.
- The length of a voice message is not stored; the player reads it from the file.
- Deleting a post leaves other users' comments in Firestore, where an administrator can remove them.

Known limitations are listed in `docs/student_notes.md`, section 9.

## Completed tasks

### Phase 0 — Bootstrap
- [x] Build environment checked (JAVA_HOME, Gradle wrapper)
- [x] Firebase project, Cloudinary keys and emulator configured
- [x] Version catalog + §2 dependencies (Room/KSP, Nav+SafeArgs, Firebase, osmdroid, Coil, Media3, WorkManager, DataStore, Location)
- [x] `.gitignore` (release/, build/shot*.png, .idea/)
- [x] Project documentation started
- [x] First green build

### Phase 1 — Foundations
- [x] Theme (dark default, red #E10600, light mode), strings.xml FR, colors
- [x] CruiseApp + AppContainer (manual DI) + FirebaseAvailability
- [x] core/: UiState, Result, extensions, BaseFragment, GenericListAdapter, DateFormats, Validators, PolylineCodec, GeoUtils
- [x] Room: AppDatabase, all entities + PendingOpEntity, DAOs, Converters
- [x] DataStore preferences (theme, ghost, radius, notifications, units, session)
- [x] MainActivity + nav_graph + bottom nav (5 tabs) + edge-to-edge insets + placeholder fragments
- [x] SyncManager/SyncWorker skeleton + NotificationHelper (channels)
- [x] Lint HardcodedText = error; tests Validators/PolylineCodec/GeoUtils/DateFormats
- [x] Lint and emulator check

### Phase 2 — Auth and roles (§5.1, §5.10)
- [x] Design system (docs/DESIGN.md, fonts, colors, shapes, component styles, bottom nav)
- [x] AuthDataSource + FirestoreDataSource (users, usernames) + AuthRepo/UserRepo
- [x] Splash (ProgressBar) → session check → Home/Login
- [x] Login (validation, French error mapping) + demo buttons (member/admin, auto-create)
- [x] Sign-up (unique username, password ×2, optional car)
- [x] Roles: ADMIN menu visibility, banned = read-only (RolePolicy + tests)
- [x] Seed §5.10 (idempotent): 3 groups, 6 events, 8 posts, fictional friends' locations
- [x] firestore.rules v1 + firebase.json + .firebaserc, deployed
- [x] Lint and emulator check

### Phase 3 — Profile, friends, preferences (§5.5)
- [x] Saira Semi Condensed display font not rendering (provider fetch), fixed
- [x] Profile screen (avatar camera/gallery, bio, car, stats) + edit
- [x] MediaStorage (Cloudinary unsigned + Local fallback) with progress
- [x] Friends: search by username, requests send/accept/decline, list sorted (active/alpha) + tests
- [x] Settings (DataStore): theme, ghost mode, radius, notifications, units
- [x] Lint and emulator check

### Phase 4 — Groups and chat (§5.2)
- [x] GroupRepo: create, public list + search, join by code, leave, members (promote/remove), share code intent
- [x] Group detail with tabs Chat · Membres · Événements
- [x] Chat: realtime text, photos, voice messages (MediaRecorder + playback)
- [x] « Salon vocal & musique » placeholder
- [x] Lint and emulator check

### Phase 5 — Events (§5.3)
- [x] EventRepo + rules-shaped queries (PUBLIC + GROUPS array-contains-any)
- [x] Home list: cards, tag colors, distance, capacity bar, sort/filter/search (EventFilter + tests)
- [x] Creation wizard (type → details → date → map points → visibility → capacity) + EventValidator tests
- [x] OsrmApi (HttpURLConnection) + ProgressBar + fallback straight lines
- [x] Detail: map + path, CountDownTimer, participants, join/leave, implicit intents (maps, dial, sms, share, calendar)
- [x] Admin cancel/hide event
- [x] Lint and emulator check

### Phase 6 — Map, location, ongoing sortie (§5.4)
- [x] LocationTracker + LocationRepo (audience = friends ∪ group members, tests)
- [x] Map screen: friends/members markers (« il y a X min »), nearby events radius, 60 s refresh, ghost mode
- [x] Runtime permissions with rationale + refusal handling
- [x] Ongoing sortie: CruiseForegroundService (location type), live map, stopwatch 1 s, progress bar, stop-reached notification (< 300 m), end
- [x] Lint and emulator check

### Phase 7 — Forum (§5.6)
- [x] ForumRepo: feed, like, comments, report; sort recent/popular, tag filter, search (tests)
- [x] Post creation: text + photo/video (camera/gallery), determinate upload ProgressBar
- [x] Post detail: comments, video playback (Media3)
- [x] Admin: pin, hide, delete
- [x] Lint and emulator check

### Phase 8 — Admin + final rules (§5.7)
- [x] Admin dashboard counters, users (ban/unban), reports queue, moderation; sorted/filtered lists
- [x] Final firestore.rules + firestore.indexes.json
- [x] firestore-tests/ (rules-unit-testing) via emulators:exec, every role/collection
- [x] Deploy rules + indexes
- [x] Lint and emulator check

### Phase 9 — Sync and notifications (§5.8, §5.9)
- [x] Sync hardening: PendingOp queue, backoff, LWW merge, listeners limits + detach on logout (tests with fakes)
- [x] Sync indicator in profile + « Synchroniser maintenant » with ProgressBar
- [x] ReminderWorker (1 h / 15 min), message/friend-request notifications, deep links, POST_NOTIFICATIONS
- [x] Lint and emulator check

### Phase 10 — Finishing
- [x] Foreground service checked on the emulator: tracking, notification, stop reached
- [x] Empty/error/loading states, contentDescriptions, app icon
- [x] README + complete student_notes
- [x] Final review against the rubric, and fixes
- [x] Final build, tests and lint, debug APK

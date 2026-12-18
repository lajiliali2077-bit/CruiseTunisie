# PROGRESS — Cruise Tunisie

## Resume
- PROJECT COMPLETE
- Phase/task: all phases done (11.2 waits for the owner, referenced in OWNER_TODO)
- Last done: final review fixes pushed, rules redeployed, APK in release/CruiseTunisie-debug.apk, final gate assembleDebug testDebugUnitTest lintDebug BUILD SUCCESSFUL
- Next: only if the owner ticks an option in OWNER_TODO (SPEC §7) -> Phase 11.2
- Uncommitted: none
- Shell: Git Bash (Bash tool) works; JAVA_HOME = Android Studio JBR; `./gradlew` OK
- Env: google-services.json present (project `cruise-tunisie`), Cloudinary keys set, firebase CLI logged in, AVD `Medium_Phone_API_37.0`, origin = GitHub

## Decisions to review
- 2026-12-18 | Final review fixes: video player first-open bug, rules (banned self-join/usernames, moderators only remove MEMBERs, ownerId locked) 149/149 tests + redeployed, optional organizer phone in wizard, app-level 60 s location publishing (ProcessLifecycleOwner), listeners started from CruiseApp, logout stops FGS, nav double-tap guards | verified findings
- 2026-12-18 | Not fixed, documented: ongoing public sortie map shows only friends/group co-members | needs a new rule + listener
- 2026-12-18 | Moderators can no longer edit group name/description (rules) | no app flow uses it; least privilege
- 2026-12-18 | Group/chat list errors ask the user to reopen the screen (no in-place retry) | Room flow completes on error, retry plumbing judged not worth it
- 2026-12-18 | Adaptive launcher icon: chamfered red C route mark on navy, monochrome layer for themed icons | brand identity
- 2026-12-18 | App locale forced to fr-FR (AppCompatDelegate.setApplicationLocales from MainActivity + localeConfig) | Material date/time pickers showed English on an English phone (§15)
- 2026-12-18 | FGS check left a FINISHED test event « Test suivi GPS » (admin, 18 déc.) in Firestore; past events are not synced, so it is invisible | no delete action for finished events
- 2026-12-18 | Event listeners limited to startAt >= now-6h, orderBy startAt, limit 200; member post queries orderBy createdAt desc limit 100; 6 composite indexes deployed | SPEC 5.8 bounded listening
- 2026-12-18 | Added testImplementation org.json:json 20260814 (mature stable release) so SyncLogic.mergeJson is tested on the JVM | android.jar stubs org.json
- 2026-12-18 | Sync drain stops at the first RETRY to keep write order; op dropped after 5 attempts | ordering over throughput
- 2026-12-18 | Rules tests: @firebase/rules-unit-testing 5.0.2 + firebase 12.19.0, node:test; run with JBR (Java 25) first on PATH: firebase emulators:exec --only firestore --project demo-cruise "npm --prefix firestore-tests test" | firebase-tools 16 needs Java 25
- 2026-12-18 | Rules hardening: banned users cannot delete, new profiles start with empty groupIds, join needs read access, usernames re-set by owner allowed | found by emulator tests
- 2026-12-18 | Known rule limits kept: joining a private group by id (code checked in app), counters ±1 without matching doc | simplicity, documented
- 2026-12-18 | Admin counters as 2x2 grid; dialogs without surface tint (navy) | labels broke mid-word; red tint made dialogs purple
- 2026-12-18 | Member post queries have no orderBy (sorted in Room/ForumLogic) | avoids composite index hidden+createdAt
- 2026-12-18 | Deleting a post leaves others' comments in Firestore (rules: only comment author/admin delete) | Room cleaned; admin can purge
- 2026-12-18 | Report targetType stored upper case (POST/COMMENT/USER/EVENT), status OPEN | matches ReportEntity
- 2026-12-18 | Map tracking driven by a permission StateFlow + flatMapLatest (lint RepeatOnLifecycleWrongUsage) ; locate-me zoom 12 | friends in Grand Tunis visible at once
- 2026-12-18 | Location publish not confirmed in 5 s returns a failure but stays in the Firestore cache | fixes are frequent, UI ignores it
- 2026-12-17 | Event queries have no startAt/hidden filters; past and hidden events filtered client-side by EventFilter | avoids composite indexes (SPEC §4)
- 2026-12-17 | Organizer added as first participant on create | organizer counts in capacity
- 2026-12-17 | Phase 8 to verify with emulator: events list query with groupIds array-contains-any vs rule groupIds.hasAny(user.groupIds) (no PERMISSION_DENIED seen on device) | rules proof of list queries
- 2026-12-17 | Group join/leave/create use one Firestore WriteBatch (SDK offline queue) instead of PendingOps | rules need atomic group+member+users.groupIds changes
- 2026-12-17 | Removed member keeps a stale users.groupIds entry (others cannot edit it) | may still see GROUPS-visibility events until they leave
- 2026-12-17 | Voice note duration not stored (no field in data model); player reads it | stays on SPEC data model
- 2026-12-17 | ksp.incremental=false in gradle.properties | KSP snapshot error "Number of loaded files in snapshots differs" broke builds intermittently
- 2026-12-17 | Display font requested as Saira width 87.5 (semi-condensed) via provider | "Saira Semi Condensed" family did not resolve through the GMS font provider
- 2026-12-17 | Friend writes: Room + direct Firestore (5 s), fallback PendingOp; possible duplicate push is idempotent or dropped after 5 tries | realtime for the other user + offline support
- 2026-12-17 | Toolbar text actions forced to sentence case (actionMenuTextAppearance) | owner: no generic all-caps look
- 2026-12-17 | Demo seed: Room awaited, Firestore part in background (appScope), parallel per section; group joins sequential | login was ~40 s with sequential round trips
- 2026-12-17 | OWNER: brand identity navy blue + red (dark bg #0A1428, red #E10600); sleek, original design system in docs/DESIGN.md | owner request, overrides SPEC black/charcoal
- 2026-12-17 | users.groupIds mirrors group membership (appended last + existsAfter member doc in rules) | lets rules authorize GROUPS events queries without per-group loops
- 2026-12-17 | Demo seed written by the app under ids prefixed demo_ (rules allow demo accounts to write demo_ docs) | SPEC 5.1: app creates demo data itself; rules otherwise forbid writing other users docs
- 2026-12-17 | Remote layer generic: FirestoreDataSource(set/update/delete/listen by path) + per-entity mappers; PendingOp payload = JSON of the Firestore map | one SyncWorker for all collections
- 2026-12-17 | Timestamps stored as Long epoch millis in Firestore (not Timestamp) | same type in Room/Firestore, simple LWW compare
- 2026-12-17 | Room table for groups named cruise_groups | GROUPS is an SQLite keyword
- 2026-12-17 | Theme: android:windowLightNavigationBar removed | API 27+ only (minSdk 26), edge-to-edge handles it
- 2026-12-17 | Kotlin Gradle plugin pinned to 2.4.10 (root `kotlin-android` apply false) | AGP 9.5 built-in Kotlin is 2.2.0, Firebase BoM 35 / stdlib need 2.4 metadata
- 2026-12-17 | Libraries at newest-but-one stable line (Room 2.8.4, Nav 2.10.1, Firebase BoM 35.2.0, Coil 3.6.3, osmdroid 6.1.20…) | "mature and stable" rule (SPEC §2)
- 2026-12-17 | JSON payloads via Android `org.json` (no kotlinx-serialization plugin) | one plugin less to keep compatible
- 2026-12-17 | Java/JVM target 17 (template had 11) | required by recent AndroidX/Firebase

## Phase 0 — Bootstrap
- [x] 0.1 Check shell, JAVA_HOME, gradlew, template structure
- [x] 0.2 Check google-services.json, Cloudinary keys, `firebase projects:list`, `adb devices`
- [x] 0.3 Version catalog + §2 dependencies (Room/KSP, Nav+SafeArgs, Firebase, osmdroid, Coil, Media3, WorkManager, DataStore, Location)
- [x] 0.4 `.gitignore` (release/, build/shot*.png, .idea/)
- [x] 0.5 Docs: PROGRESS, student_notes skeleton, OWNER_TODO
- [x] 0.6 First green build + commit

## Phase 1 — Foundations
- [x] 1.1 Theme (dark default, red #E10600, light mode), strings.xml FR, colors
- [x] 1.2 CruiseApp + AppContainer (manual DI) + FirebaseAvailability
- [x] 1.3 core/: UiState, Result, extensions, BaseFragment, GenericListAdapter, DateFormats, Validators, PolylineCodec, GeoUtils
- [x] 1.4 Room: AppDatabase, all entities + PendingOpEntity, DAOs, Converters
- [x] 1.5 DataStore preferences (theme, ghost, radius, notifications, units, session)
- [x] 1.6 MainActivity + nav_graph + bottom nav (5 tabs) + edge-to-edge insets + placeholder fragments
- [x] 1.7 SyncManager/SyncWorker skeleton + NotificationHelper (channels)
- [x] 1.8 Lint HardcodedText = error; tests Validators/PolylineCodec/GeoUtils/DateFormats
- [x] 1.9 Phase end: lint, smoke run, push

## Phase 2 — Auth and roles (§5.1, §5.10)
- [x] 2.0 Design system (docs/DESIGN.md, fonts, colors, shapes, component styles, bottom nav)
- [x] 2.1 AuthDataSource + FirestoreDataSource (users, usernames) + AuthRepo/UserRepo
- [x] 2.2 Splash (ProgressBar) → session check → Home/Login
- [x] 2.3 Login (validation, French error mapping) + demo buttons (member/admin, auto-create)
- [x] 2.4 Sign-up (unique username, password ×2, optional car)
- [x] 2.5 Roles: ADMIN menu visibility, banned = read-only (RolePolicy + tests)
- [x] 2.6 Seed §5.10 (idempotent): 3 groups, 6 events, 8 posts, fictional friends' locations
- [x] 2.7 firestore.rules v1 + firebase.json + .firebaserc, deployed
- [x] 2.8 Phase end: lint, smoke run, push

## Phase 3 — Profile, friends, preferences (§5.5)
- [x] 3.0 Design fix: Saira Semi Condensed display font not rendering (provider fetch) — verify/fix
- [x] 3.1 Profile screen (avatar camera/gallery, bio, car, stats) + edit
- [x] 3.2 MediaStorage (Cloudinary unsigned + Local fallback) with progress
- [x] 3.3 Friends: search by username, requests send/accept/decline, list sorted (active/alpha) + tests
- [x] 3.4 Settings (DataStore): theme, ghost mode, radius, notifications, units
- [x] 3.5 Phase end: lint, smoke run, push

## Phase 4 — Groups and chat (§5.2)
- [x] 4.1 GroupRepo: create, public list + search, join by code, leave, members (promote/remove), share code intent
- [x] 4.2 Group detail with tabs Chat · Membres · Événements
- [x] 4.3 Chat: realtime text, photos, voice messages (MediaRecorder + playback)
- [x] 4.4 « Salon vocal & musique » placeholder
- [x] 4.5 Phase end: lint, smoke run, push

## Phase 5 — Events (§5.3)
- [x] 5.1 EventRepo + rules-shaped queries (PUBLIC + GROUPS array-contains-any)
- [x] 5.2 Home list: cards, tag colors, distance, capacity bar, sort/filter/search (EventFilter + tests)
- [x] 5.3 Creation wizard (type → details → date → map points → visibility → capacity) + EventValidator tests
- [x] 5.4 OsrmApi (HttpURLConnection) + ProgressBar + fallback straight lines
- [x] 5.5 Detail: map + path, CountDownTimer, participants, join/leave, implicit intents (maps, dial, sms, share, calendar)
- [x] 5.6 Admin cancel/hide event
- [x] 5.7 Phase end: lint, smoke run, push

## Phase 6 — Map, location, ongoing sortie (§5.4)
- [x] 6.1 LocationTracker + LocationRepo (audience = friends ∪ group members, tests)
- [x] 6.2 Map screen: friends/members markers (« il y a X min »), nearby events radius, 60 s refresh, ghost mode
- [x] 6.3 Runtime permissions with rationale + refusal handling
- [x] 6.4 Ongoing sortie: CruiseForegroundService (location type), live map, stopwatch 1 s, progress bar, stop-reached notification (< 300 m), end
- [x] 6.5 Phase end: lint, smoke run, push

## Phase 7 — Forum (§5.6)
- [x] 7.1 ForumRepo: feed, like, comments, report; sort recent/popular, tag filter, search (tests)
- [x] 7.2 Post creation: text + photo/video (camera/gallery), determinate upload ProgressBar
- [x] 7.3 Post detail: comments, video playback (Media3)
- [x] 7.4 Admin: pin, hide, delete
- [x] 7.5 Phase end: lint, smoke run, push

## Phase 8 — Admin + final rules (§5.7)
- [x] 8.1 Admin dashboard counters, users (ban/unban), reports queue, moderation; sorted/filtered lists
- [x] 8.2 Final firestore.rules + firestore.indexes.json
- [x] 8.3 firestore-tests/ (rules-unit-testing) via emulators:exec, every role/collection
- [x] 8.4 Deploy rules + indexes
- [x] 8.5 Phase end: lint, smoke run, push

## Phase 9 — Sync and notifications (§5.8, §5.9)
- [x] 9.1 Sync hardening: PendingOp queue, backoff, LWW merge, listeners limits + detach on logout (tests with fakes)
- [x] 9.2 Sync indicator in profile + « Synchroniser maintenant » with ProgressBar
- [x] 9.3 ReminderWorker (1 h / 15 min), message/friend-request notifications, deep links, POST_NOTIFICATIONS
- [x] 9.4 Phase end: lint, smoke run, push

## Phase 10 — Finishing
- [x] 10.0 FGS device check: organizer starts a sortie, « Démarrer le suivi », notification + stop reached, no crash
- [x] 10.1 Empty/error/loading states, contentDescriptions, app icon
- [x] 10.2 README + complete student_notes (§9)
- [x] 10.3 Final review (rubric §6, required tests, no English UI) → fixes
- [x] 10.4 Final assembleDebug testDebugUnitTest lintDebug + APK to release/
- [x] 10.5 Push

## Phase 11 — §7 voice room / music
- [x] 11.1 OWNER_TODO item with options A/B/C (created in Phase 0)
- [ ] 11.2 Implement the ticked option (only once the owner ticks it; else referenced in OWNER_TODO) → referenced in docs/OWNER_TODO.md (item 2026-12-17 « Choix : salon vocal + musique synchronisée (SPEC §7) »), not ticked by the owner

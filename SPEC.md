# SPEC.md — Recall (Android 13, single-user)

## Product rules
- Offline-only, single user, no account/cloud. Local Room DB. Review reminders only: no study content, prompts, flashcards or quizzes.
- Ladder: Day 0 is activation; cumulative review days 0 → 1 → 5 → 14 → 32 → 67 → 102…; 5 rungs, `R1`–`R5`; R5 (+35d) repeats forever intentionally.
- Terminology: UI displays `R1`–`R5`. Triage actions are **Lapse** (back to R1; stored as `RESET`), **Snooze** (rung unchanged) and **Pass** (up one rung; stored as `DONE`). There is no Hold. Code and DB identifiers remain `rung`, `DONE`, `RESET`.
- `Ladder.kt` is the sole authority: `intervals = [1, 4, 9, 18, 35]`. Whenever a row's rung is set, `next_due = today + intervals[rung - 1]`. Single formula covers all transitions:
  - Start Day 0: rung=1 → next_due=today+1 (R1)
  - DONE at R1 → rung=2 → +4 (R2)
  - DONE at R2 → rung=3 → +9 (R3)
  - DONE at R3 → rung=4 → +18 (R4)
  - DONE at R4 → rung=5 → +35 (R5)
  - DONE at R5 → rung=5 (clamped) → +35
  - RESET (any rung): record from_rung, rung=1 → +1
  - Snooze 1d/3d: rung unchanged, next_due=today+1/+3, no review row
- `settings.ladder_days` (`"1,4,9,18,35"`) is metadata/config only (export/import, future editor). Scheduler never reads it; it reads `Ladder.kt` constants. A future ladder editor (Phase 14) rewrites `Ladder.kt` constants and `settings.ladder_days` together only if it keeps this invariant.
- Not-done items are never discarded: next_due unchanged; stay overdue; reappear daily until done.
- Due cap: the Today ledger shows 5 rows with a “Show all (N)” expander. `planned` counts all due incl. hidden.
- One table, three setups. A **standalone topic** has its own dates, stage and history. A **topic with subtopics** is a container. A **Quick reading** is a short reading. A topic’s system is optional (shown as `Untagged`).
- A **subtopic** is a topic with a parent. One level only; its own Day 0, stage, due date, history and place in Today and Stats. The parent cannot be changed after creation. A subtopic's system follows its parent's. Archiving is per topic.
- A **container** (a topic with at least one subtopic) has no scheduled, due or last-read date and cannot be started, passed, lapsed or snoozed. Adding the first subtopic removes its `activated_on` and `next_due` and takes it out of today's planned count. Its history rows are kept (past Done figures are unchanged) but not shown. Deleting the last subtopic leaves a standalone topic that has not had Day 0. Deleting a container keeps its subtopics as standalone topics.
- A topic is **Started** (the on-screen name; code says *draft*, and the database stores no name for it, only a NULL `activated_on`) until Start Day 0. It has no schedule and is excluded from Stats. Note that “Started” means *not yet on the ladder*. No split-topic. REREAD dropped. Duration cut.
- **Quick** (`is_quick`): never a container or a subtopic. Same ladder, Day 0 and actions as a standalone topic. Created by Quick add, or by the `Quick reading` chip in Add/Edit; shown with a `Quick` text label and its own Library filter.
- Measurement rule: analytics, rates and charts exist only in Stats. Streaks, goals, timers, badges, XP, confetti and decorative or warning icons exist nowhere. Today header counts (Overdue, Due now, Remaining) are operational queues, not metrics.
- Colour policy: ink is `#F5F5F7` / `#8E8E98` on black. Chromatic accents mark state only: overdue pressure, rung change, completion progress, export/sync status. On Today the one accent is overdue (header count and row status), always paired with text so colour is never the only signal. Lapse/Snooze/Pass are not red/green coded. Notifications carry no colour coding.
- Confirm/undo: Pass/Lapse/Archive/Snooze = Undo snackbar naming the topic, 5s or longer if accessibility settings ask; Delete = confirm dialog. Archive reversible. One pending Undo at a time.
- Undo: Pass deletes the inserted review row and restores rung + next_due; Lapse deletes its RESET row and restores rung + next_due; Snooze restores next_due; Archive clears archived_at. Lapse count and last-read date come from the review rows, so they follow. The latest Pass, Lapse or Snooze of each topic is also saved in `reading_undo` and stays undoable after the snackbar and after a restart (one step back; on Today only for actions made today, on the topic screen on any day). An undo on a later day corrects the `daily_stats` rows since.
- Tap: **Pass** button on the right edge (or right-swipe) passes; tapping the row opens its drawer; Snooze and Archive are in the drawer. See Today below.
- Review actions: `reviews.action` holds only `DONE` and `RESET`. Snooze changes `next_due` only; archive sets `archived_at` only.
- Foreign keys & delete guards: `topics.parent_id` ON DELETE SET NULL; `topics.system_id` ON DELETE RESTRICT, so deleting a system is blocked while **any** topic references it (active or archived). Deleting a topic cascades its `reviews` after confirm. Active/overdue queries filter `archived_at IS NULL`.

## Tech stack
- Kotlin + Jetpack Compose Material3; Room; WorkManager; Navigation Compose; ViewModel + StateFlow; no DI.
- minSdk 33, target/compileSdk 34, JDK 17. Debug APK only, signed with one fixed key supplied through environment variables (CI: Actions secrets); the key is never committed. No release build.
- Charts: hand-rolled Compose Canvas.
- CI: `.github/workflows/build.yml` on pull requests and pushes to `main`, superseded runs cancelled → JDK17 + Android SDK + `gradle/actions/setup-gradle@v4` → `gradle testDebugUnitTest` → `gradle assembleDebug` → upload artifact `recall-debug.apk` (`recall-debug-UNSTABLE-KEY.apk` if no key is configured). No committed wrapper jar; invoke `gradle`, not `./gradlew`.
- App name: Recall. Package: `com.recall.app`. Icon: 3 stacked bars. Follow device rotation.
- Theme: pure-black AMOLED only. Background/surface `#000000`, sheets and menus `#0A0A0C`, 1dp dividers `#1C1C21`, all `surfaceContainer*` roles overridden, tabular numerals (`tnum`) in all typography, black launch window. Material Symbols outlined.
- Navigation: bottom tabs Today · Library · Stats + top-bar gear → Settings.

## Folder structure
```text
recall/
├─ settings.gradle.kts
├─ build.gradle.kts
├─ gradle.properties
├─ .github/workflows/build.yml
└─ app/
   ├─ build.gradle.kts
   └─ src/
      ├─ main/
      │  ├─ AndroidManifest.xml
      │  └─ java/com/recall/app/
      │     ├─ RecallApp.kt
      │     ├─ MainActivity.kt
      │     ├─ data/{Entities.kt, Dao.kt, AppDatabase.kt, Migrations.kt, SchemaSql.kt, MasterList.kt, Repository.kt, DataTransfer.kt, StatsCalculator.kt}
      │     ├─ scheduler/{Ladder.kt, Scheduler.kt}
      │     ├─ work/{DigestWorker.kt, ExportReminderWorker.kt}
      │     ├─ export/ExportImport.kt
      │     └─ ui/
      │        ├─ theme/Theme.kt
      │        ├─ Nav.kt, Labels.kt
      │        ├─ components/{DueRow.kt, Charts.kt, ConfirmDialogs.kt, UndoSnackbar.kt}
      │        ├─ today/{TodayScreen.kt, TodayViewModel.kt}
      │        ├─ library/{LibraryIndex.kt, LibraryScreen.kt, QuickAddDialog.kt, QuickAddViewModel.kt, QuickInput.kt, MasterListScreen.kt, MasterListViewModel.kt, TopicDetailScreen.kt, TopicDetailViewModel.kt, AddEditScreen.kt, LibraryViewModel.kt}
      │        ├─ stats/{StatsScreen.kt, StatsViewModel.kt}
      │        └─ settings/{SettingsScreen.kt, SettingsViewModel.kt}
      └─ test/java/com/recall/app/{scheduler/{SchedulerTest.kt, LedgerTest.kt}, data/{StatsCalculatorTest.kt, RepositoryTest.kt, FakeDatabase.kt, MigrationTest.kt, BackupTest.kt, MasterListTest.kt}, ui/library/{LibraryIndexTest.kt, QuickInputTest.kt}}
```
`SchedulerTest.kt` is pure JVM (JUnit only; zero Android/Room/Robolectric imports) so Phase 2 passes before Phase 3 exists. `TopicDetailViewModel.kt` is separate from `LibraryViewModel.kt`.

## Data schema
Room version 4. A version 1 database is dropped on upgrade, not migrated. Versions 2 and 3 migrate in place (2→3 adds `parent_id`; 3→4 adds `is_quick` and `reading_undo`, and removes the dates of any topic that has subtopics). Never rebuild `topics` in a migration: dropping it cascades to `reviews`.
```sql
systems(id TEXT PK, name TEXT UNIQUE, sort_order INT)
topics(
  id TEXT PK,
  title TEXT NOT NULL,
  system_id TEXT NULL REFERENCES systems(id) ON DELETE RESTRICT,
  note TEXT NULL,                  -- not shown; preserved from version 1 backups
  rung INT NOT NULL DEFAULT 1,     -- 1..5, enforced in code
  next_due TEXT NULL,              -- local ISO yyyy-MM-dd; NULL before Day 0 and for containers
  activated_on TEXT NULL,          -- Day 0; NULL while Started and for containers
  archived_at INTEGER NULL,
  created_at INTEGER NOT NULL,
  parent_id TEXT NULL REFERENCES topics(id) ON DELETE SET NULL, -- subtopic; one level, enforced in code
  is_quick INTEGER NOT NULL DEFAULT 0
)
reading_undo(
  topic_id TEXT PK REFERENCES topics(id) ON DELETE CASCADE,
  action TEXT,                     -- 'PASS', 'LAPSE' or 'SNOOZE'
  review_id TEXT NULL,             -- NULL for SNOOZE
  before_rung INT, before_due TEXT, after_rung INT, after_due TEXT,
  acted_at INTEGER
)
reviews(
  id TEXT PK,
  topic_id TEXT NOT NULL REFERENCES topics(id) ON DELETE CASCADE,
  action TEXT,                     -- 'DONE' or 'RESET'
  from_rung INT NULL,
  due_date TEXT NOT NULL,          -- snapshot of next_due at action
  done_at INTEGER NOT NULL         -- epoch millis
)
daily_stats(date TEXT PK, planned INT, done INT, overdue_end INT, new_started INT)
settings(key TEXT PK, value TEXT)  -- schema_version=4, ladder_days="1,4,9,18,35" (metadata only; Ladder.kt owns transitions)
```
Indices: `topics(next_due)`, `topics(system_id)`, `topics(parent_id)`, `reviews(topic_id)`, `reviews(done_at)`.

Derived rules:
- repetitions = count of DONE rows for topic.
- new started = topics whose `activated_on` falls on the date or range.
- on-time = DONE with local done date <= due_date.
- avg lateness = mean days late across late DONE.
- reset rate per rung = RESET grouped by from_rung / all reviews from that rung.
- snoozing moves `next_due`, so a snoozed review that is passed by the new date counts as on time; Stats says so.
- planned counts all due incl. rows behind the cap.
- active topics exclude Started topics, containers and archived rows.
- ViewModels expose immutable StateFlow; Repository is sole DB writer; Scheduler is pure.

## Screens
These describe the Phase 13 target. The code reaches it PR by PR (see Phase 13 below).

- **Today:** sticky header `Overdue · Due now · Remaining` (Remaining = all pending, including rows behind the cap). One flat ledger, oldest due first, cap 5 + `Show all (N)`. Row: title (max 2 lines), `in <parent>` for a subtopic, system tag (`Untagged` if none), rung, due/overdue status, 48dp **Pass** button on the right edge; right-swipe also passes and has a TalkBack custom action. Tapping the row opens one inline drawer: due date, last reviewed, lapse count, then three equal buttons **Lapse · Snooze · Pass** (Snooze = 1d) and an overflow with Snooze 3d / Archive. Buttons disable while an action runs. The open drawer scrolls into view and the snackbar never covers it. Empty states distinguish “no topics” from “queue clear” and show the next due date.
- **Library:** system-grouped index with filter chips (All, each system, Quick, Started) and rung per topic; All and system chips include Started items, marked `Started`; every unarchived Started row has a one-tap `Start Day 0`; a container shows its subtopic count and no stage or button; subtopics are indented under their parent, or say `in <parent>` when the parent is not listed; search across active and archived; `Master list` and Archived entries. An empty system can be deleted from its own filter.
- **Quick add:** text button in the top bar of Today and Library. Enter saves the line as a Started Quick reading and keeps the field open; pasted lines each become one; `Add` saves what is left and closes. It files into the selected Library system, otherwise `Untagged`.
- **Master list:** per system (and Untagged): multiline field, one topic per line. Lines are trimmed, inner spaces collapsed, blanks ignored. A title already in that system (any kind, archived included; case ignored) or repeated in the paste is skipped. `New N · Skipped M` and the skipped titles show before adding. New lines become Started standalone topics. The screen lists everything in the system.
- **Add/Edit:** title + optional system (inline “New system”), sticky save bar. A subtopic shows its parent instead of a system picker. `Quick reading` chip for a topic outside any group. Primary action `Save` (Started when adding); secondary `Save & Start Day 0` while the topic is Started and not a container. No note field.
- **Topic detail:** title, system tag, rung, next due, lapse count, review history ledger. Overflow: Edit, Snooze 1d / 3d, Archive or Unarchive, Delete (confirm). Lapse/Pass when due; Start Day 0 while Started; `Undo <action> · <date>` for the latest reading action. A top-level topic that is not Quick lists its subtopics (open, Start Day 0, add); a container shows no dates or history; a subtopic links to its parent.
- **Stats:** pills Today / This Week / This Month (default Week); one layout with `showDetails` (default **false**). Always visible: planned vs done bar with %, on-time rate, average lateness, overdue now, new started, rung distribution R1–R5 (horizontal bars), per-system completion. `Details (5 more)`: 12-week activity heatmap (84 days), 7-day forecast, coverage 30d (% + active topic count), 8-week completion trend (line), reset rate per rung; Export CSV. No time invested.
- **Settings:** grouped console: Scheduler & Ladder, Background Workers, Data Transfer (JSON + CSV export, JSON import with confirm), Destructive Actions (type DELETE). Also notification status, ColorOS battery guidance, Archived, About.

## Notifications
- One silent digest daily at 06:00 (low importance, no sound). The digest run also opens the day (`openDay`) so unopened days still count towards Planned. First launch: one-time skippable screen requesting POST_NOTIFICATIONS + ColorOS battery-optimization guidance.
- Digest: `3 topics due today · 1 overdue`; if 0 due but overdue>0: `2 overdue · nothing due today`; if 0 due 0 overdue: `Nothing due — read something new`, suppressed after 3 consecutive 0-due days until due/overdue exists. Never per-topic.
- Weekly export reminder Sunday 18:00 only if >=1 DONE row that week; deep-links to export sheet. No reminder on zero-progress weeks, or if a backup was exported recently. Both workers retry a few times before waiting for the next slot.
- `daily_stats`: on first open after midnight set planned/overdue_end/new_started; update done/new_started on actions and overdue_end on next open; undo reconciles per Product rules.
- ColorOS guidance: concise in-app steps + try OEM battery-settings intents with fallback to `Settings.ACTION_APPLICATION_DETAILS_SETTINGS`; never assume a guaranteed Android 13 OEM API or exact alarm timing.

## Build phases (one per AI handoff)
1. **Scaffold + CI:** Gradle files, manifest, MainActivity, Theme.kt, `build.yml`; push produces `recall-debug.apk` artifact.
2. **Scheduler + tests:** `Ladder.kt` (constants + formula), `Scheduler.kt`, pure-JVM `SchedulerTest.kt`, grouped tests: (a) parameterized full progression R1→R2 +4, R2→R3 +9, R3→R4 +18, R4→R5 +35, R5→R5 +35; (b) create + RESET → rung 1, +1; (c) snooze 1d/3d → today+1/+3, rung unchanged; (d) overdue cap 5; (e) planned counts all incl. hidden quick; (f) archive hides from due; (g) parent hidden/resumes by active subtopics; (h) new-started first-row rule; (i) day boundary via LocalDate.
3. **Data layer:** `Entities.kt`, `Dao.kt`, `AppDatabase.kt`, `Repository.kt`; FKs RESTRICT/CASCADE, indices, transactions.
4. **App shell:** `Nav.kt`; 3 tabs + gear Settings; theme switching; rotation.
5. **Today screen:** `TodayScreen.kt`, `TodayViewModel.kt`, `DueRow.kt`, `UndoSnackbar.kt`; header, unboxed tree layout with system headers + connector guides/indent, separate Quick section, caps/expanders, right-side circular checkbox + dim/sort-to-bottom + undo, long-press menu (`Reset to Stage 1`), empty state.
6. **Library:** `LibraryScreen.kt`, `LibraryViewModel.kt`; counts, drill-down, search, archived, Quick entry, FAB.
7. **Add/Edit:** `AddEditScreen.kt`; inline new system, kind/parent rules, note, delete guards (archived children included).
8. **Topic detail:** `TopicDetailScreen.kt`, `TopicDetailViewModel.kt`; metadata (`Stage X/5`), linked quick, history (`Stage` label), add subtopic, overflow actions (`Reset to Stage 1`), archive/unarchive, delete.
9. **Notifications:** `DigestWorker.kt`; permission + ColorOS screen; silent channel; silence rule; settings banner.
10. **Export/Import + Settings:** `ExportImport.kt`, `SettingsScreen.kt`, `SettingsViewModel.kt`; JSON+CSV, picker/share, replace import, clear data; `ExportReminderWorker.kt`.
11. **Stats data:** daily_stats snapshot writer on open/actions; overdue_end update; query helpers; undo reconciliation.
12. **Stats UI:** `StatsScreen.kt`, `StatsViewModel.kt`, `Charts.kt`; all Tier C cards/charts with Stage labels (`S1 +1d`…), forecast totals + `T+S / Q` breakdown, reset-rate caption, segmented ranges, CSV button.
13. **UI overhaul:** six PRs, below.
14. **Optional deferred:** global ladder editor in Settings (validated strictly increasing intervals; updates `Ladder.kt` constants and `settings.ladder_days` together; non-retroactive; import/export; tests). Not v1.

Each phase must compile and be independently verifiable; do not add features not listed above.

## Phase 13: UI overhaul
One PR at a time; each must pass CI before the next starts.

1. Signing and CI, repo cleanup, README, this spec, `StatsCalculatorTest`.
2. Theme and navigation (3 tabs + gear stay).
3. Today and triage.
4. Started / Day 0 and flattening: 4a schema, migration, export/import; 4b Library, Detail, Add/Edit.
5. Stats.
6. Settings, workers, CSV.

### Started and Day 0 (PR 4)
- Adding a topic creates a **Started** item: unscheduled, in the library only. **Start Day 0** activates it: R1, `next_due` = activation date + 1.
- Started items are excluded from Today, its counts and the digest by the DAO queries, and from every current Stats figure and denominator by `StatsCalculator`. Containers are excluded the same way.
- `New started` = topics activated on that date (replaces “first review row”).
- Export/import preserve Started state, `parent_id` and `is_quick` (backup schema 4). Schemas 2 and 3 import; dated containers lose their dates on import. v1 backups import flattened, their topics activated on their creation date, quick items as Quick readings. `reading_undo` is not backed up.

### Flattening (PR 4)
Existing subtopics and quick items become ordinary topics without losing schedule or history, so no parent is left hidden from review. From then on there is one kind of item. (Versions 3 and 4 later added parents and Quick readings; see Product rules. They do not restore links flattened here.)

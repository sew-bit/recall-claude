# ARCHITECTURE.md — Recall

> Schema 5 (SPEC.md is current): six rungs `[1,4,9,18,35,70]`; `ReviewAction` adds `HOLD`; Lapse drops two rungs; `TopicEntity` adds `startedOn`, `postponedUntil`, `dueAnchor`; `Repository` adds `observeStarted`, `startReading`, `stopReading`, `postponeReading`, `hold`; split topics keep their dates; `scheduler/StartedRotation.kt` picks the topic for the bottom line.

> Phase 13 (see SPEC.md) supersedes this file where they differ. These contracts describe Phases 1–12.
>
> Since Phase 13 PR 4 there is one kind of topic. `Kind`, `parentId`, the subtopic/quick rules, the version 1 schema and the Library drill-down routes below are history; see SPEC.md for the current schema and screens.

## 1. Kotlin contracts

Declarations only; bodies are omitted. `rung` is the internal name, and the UI always says `Stage`.

### `scheduler/Ladder.kt`

```kotlin
object Ladder {
    val intervals: List<Int> = listOf(1, 4, 9, 18, 35)
    const val MIN_RUNG = 1
    const val MAX_RUNG = 5

    fun intervalFor(rung: Int): Int                      // require(rung in 1..5)
    fun nextDue(rung: Int, today: LocalDate): LocalDate  // today + intervals[rung - 1]
    fun advance(rung: Int): Int                          // min(rung + 1, 5)
}
```

### `scheduler/Scheduler.kt` (pure JVM: no Android or Room imports)

```kotlin
enum class Kind { TOPIC, SUBTOPIC, QUICK }
enum class ReviewAction { DONE, RESET }
enum class Snooze(val days: Long) { ONE_DAY(1), THREE_DAYS(3) }

data class Schedule(val rung: Int, val nextDue: LocalDate)
data class SchedItem(
    val id: String, val kind: Kind, val parentId: String?,
    val rung: Int, val nextDue: LocalDate,
    val archived: Boolean, val createdAt: Long
)
data class ReviewFact(val topicId: String, val action: ReviewAction, val doneAt: Instant)
data class DueSet(val tree: List<SchedItem>, val quick: List<SchedItem>)
data class Capped<T>(val visible: List<T>, val hidden: List<T>)

object Scheduler {
    const val DAILY_CAP = 5

    fun create(today: LocalDate): Schedule                   // rung 1, +1
    fun done(current: Schedule, today: LocalDate): Schedule  // advance, then nextDue
    fun reset(today: LocalDate): Schedule                    // rung 1, +1
    fun snooze(current: Schedule, by: Snooze, today: LocalDate): Schedule  // rung unchanged

    /** Not archived, and not a TOPIC with an active SUBTOPIC. QUICK children never hide a parent. */
    fun isSchedulable(item: SchedItem, all: List<SchedItem>): Boolean

    /** Schedulable and nextDue <= today, ordered by nextDue, then createdAt. Uncapped. */
    fun dueSet(all: List<SchedItem>, today: LocalDate): DueSet

    /** ASSUMPTION: a display cap of 5 rows per section, not a daily completion quota. */
    fun <T> cap(rows: List<T>, expanded: Boolean): Capped<T>

    fun planned(all: List<SchedItem>, today: LocalDate): Int  // includes hidden rows

    /** Topics whose first DONE or RESET row falls on `date`. */
    fun newStartedIds(reviews: List<ReviewFact>, date: LocalDate, zone: ZoneId): Set<String>

    fun localDate(instant: Instant, zone: ZoneId): LocalDate
}
```

### `data/Repository.kt` (sole DB writer)

```kotlin
data class TopicDraft(
    val title: String, val kind: Kind,
    val systemId: String?, val parentId: String?, val note: String?
)

sealed interface SaveResult {
    data class Saved(val id: String) : SaveResult
    data class Invalid(val reason: InvalidReason) : SaveResult
}
enum class InvalidReason {
    BLANK_TITLE, BLANK_NAME, DUPLICATE_NAME, SYSTEM_REQUIRED,
    PARENT_REQUIRED, BAD_PARENT, KIND_CHANGED
}

sealed interface DeleteResult {
    data object Deleted : DeleteResult
    data class Blocked(val activeRefs: Int, val archivedRefs: Int) : DeleteResult
    data object NotFound : DeleteResult
}

sealed interface UndoToken {
    val topicId: String
    data class Done(override val topicId: String, val reviewId: String,
                    val before: Schedule, val after: Schedule) : UndoToken
    data class Reset(override val topicId: String, val reviewId: String,
                     val before: Schedule, val after: Schedule) : UndoToken
    data class Snoozed(override val topicId: String,
                       val before: Schedule, val after: Schedule) : UndoToken
    data class Archived(override val topicId: String, val archivedAt: Long) : UndoToken
}

sealed interface ActionResult {
    data class Success(val undo: UndoToken) : ActionResult
    data object NotEligible : ActionResult
    data object NotFound : ActionResult
}
enum class UndoResult { RESTORED, STALE }
enum class ThemeMode { LIGHT, DARK, AMOLED }  // ASSUMPTION: default DARK

data class TodaySnapshot(
    val systems: List<SystemEntity>,
    val topics: List<TopicEntity>,   // all rows, including archived
    val doneTodayIds: List<String>   // completion order
)
data class TopicDetail(
    val topic: TopicEntity, val systemName: String?, val parentTitle: String?,
    val linkedQuick: List<TopicEntity>, val recent: List<ReviewEntity>,
    val totalReviews: Int, val repetitions: Int, val schedulable: Boolean
)
data class DigestCounts(val dueToday: Int, val overdue: Int)

class Repository(
    private val db: AppDatabase,
    private val clock: () -> Clock = { Clock.systemDefaultZone() }
) {
    // Phase 3: reads
    fun observeToday(date: LocalDate): Flow<TodaySnapshot>
    fun observeSystems(): Flow<List<SystemEntity>>
    fun observeSystemCounts(): Flow<List<SystemCounts>>
    fun observeSystemTopics(systemId: String): Flow<List<TopicEntity>>
    fun observeChildren(parentId: String): Flow<List<TopicEntity>>
    fun observeQuick(): Flow<List<TopicEntity>>
    fun observeArchived(): Flow<List<TopicEntity>>
    fun search(query: String): Flow<List<TopicEntity>>  // active + archived
    fun observeDetail(topicId: String): Flow<TopicDetail?>
    fun observeTheme(): Flow<ThemeMode>
    suspend fun getTopic(id: String): TopicEntity?

    // Phase 3: writes
    suspend fun setTheme(mode: ThemeMode)
    suspend fun createSystem(name: String): SaveResult
    suspend fun deleteSystem(id: String): DeleteResult
    suspend fun createTopic(draft: TopicDraft): SaveResult
    suspend fun updateTopic(id: String, draft: TopicDraft): SaveResult
    suspend fun deleteTopic(id: String): DeleteResult
    suspend fun markDone(id: String): ActionResult
    suspend fun reset(id: String): ActionResult
    suspend fun snooze(id: String, by: Snooze): ActionResult
    suspend fun archive(id: String): ActionResult
    suspend fun unarchive(id: String)
    suspend fun undo(token: UndoToken): UndoResult
    suspend fun openDay(today: LocalDate)  // no-op until Phase 11

    // Phase 9
    suspend fun digestCounts(today: LocalDate): DigestCounts

    // Phase 10
    suspend fun hasDoneThisWeek(today: LocalDate): Boolean  // ASSUMPTION: week is Mon–Sun
    suspend fun exportSnapshot(): ExportSnapshot
    suspend fun replaceAll(snapshot: ExportSnapshot)
    suspend fun clearAll()

    // Phase 11
    fun observeStats(range: StatsRange): Flow<StatsData>
}

data class ExportSnapshot(
    val systems: List<SystemEntity>, val topics: List<TopicEntity>,
    val reviews: List<ReviewEntity>, val dailyStats: List<DailyStatEntity>,
    val settings: List<SettingEntity>
)
```

**Action rules**

- `markDone` and `snooze` require a schedulable topic with `nextDue <= today` (ASSUMPTION).
- `reset` and `archive` require a non-archived topic.
- `DONE` and `RESET` rows both store `from_rung` (ASSUMPTION) and the old `next_due` as `due_date`.
- ASSUMPTION: TOPIC and SUBTOPIC require a system; a SUBTOPIC inherits its parent's. QUICK may have none.
- A parent must be a non-archived TOPIC.
- **Exception (`updateTopic` only):** a topic may keep its existing archived parent if `parentId` is unchanged, so it stays editable until the parent is unarchived or the topic is moved. The parent must still exist and be a `TOPIC`. `createTopic`, and any change to a different parent, require a non-archived `TOPIC`.
### Stats types (added to `Repository.kt` in Phase 11)

```kotlin
enum class StatsRange { TODAY, WEEK, MONTH }  // default WEEK
data class DayValue(val date: LocalDate, val done: Int)
data class WeekValue(val weekStart: LocalDate, val done: Int)
data class SystemCompletion(val systemName: String, val done: Int, val planned: Int)
data class ForecastDay(val date: LocalDate, val topicsAndSubtopics: Int, val quick: Int) {
    val total: Int           // shown above the bar
    val breakdown: String    // "T+S $topicsAndSubtopics / Q $quick"
}
data class StatsData(
    val planned: Int, val done: Int,
    val onTimePercent: Int?, val avgLatenessDays: Double?,
    val overdueNow: Int, val newStarted: Int,
    val stageCounts: List<Int>,          // S1..S5, active schedulable topics
    val perSystem: List<SystemCompletion>,
    val heatmap: List<DayValue>,         // 84 days
    val forecast: List<ForecastDay>,     // 7 days
    val coverage30dPercent: Int?,
    val trend: List<WeekValue>,          // 8 weeks
    val resetRatePercent: List<Int?>     // S1..S5; null when there are no reviews
)
```

ASSUMPTION definitions:

- Coverage: share of active schedulable topics with at least one DONE in the last 30 days.
- Per-system completion: `done / (done + currently due)` for the range.
- Forecast: today's bar includes overdue items. It does not simulate future reviews.
- Reset rate at Stage k: `RESET from k / (DONE from k + RESET from k)`.

### ViewModel StateFlows

Each ViewModel takes `Repository` through a `companion object factory(repository)`. Public flows are read-only `StateFlow`.

```kotlin
// today/TodayViewModel.kt
enum class Section { TREE, QUICK }
data class TodayRow(val id: String, val title: String, val kind: Kind,
                    val isOverdue: Boolean, val isDone: Boolean)
sealed interface TodayNode {
    data class ParentLabel(val id: String, val title: String) : TodayNode  // no checkbox
    data class Item(val row: TodayRow, val depth: Int) : TodayNode         // 0 topic, 1 subtopic
}
data class SystemGroup(val systemId: String, val name: String, val nodes: List<TodayNode>)
data class TodayUiState(
    val loading: Boolean = true,
    val dueToday: Int = 0, val overdue: Int = 0, val done: Int = 0,
    val tree: List<SystemGroup> = emptyList(),
    val quick: List<TodayRow> = emptyList(),
    val treeTotal: Int = 0, val quickTotal: Int = 0,  // N in "Show all (N)"
    val treeExpanded: Boolean = false, val quickExpanded: Boolean = false
)
data class PendingUndo(val token: UndoToken)

class TodayViewModel(repository: Repository) : ViewModel() {
    val uiState: StateFlow<TodayUiState>
    val pendingUndo: StateFlow<PendingUndo?>
    fun refreshDay()                       // on every resume; calls openDay
    fun markDone(id: String)
    fun snooze(id: String, by: Snooze)
    fun resetToStage1(id: String)
    fun archive(id: String)
    fun undo()
    fun toggleExpanded(section: Section)
}
```

Today row assembly:

1. In each section, list pending rows (`nextDue` ascending), then done-today rows.
2. Apply the cap to that flat list. Done rows may fall under the expander.
3. Group the tree section by system `sort_order`; done rows sink to the bottom of their system group.
4. `dueToday` and `overdue` are exclusive counts of all pending items, including hidden ones.

```kotlin
// library/LibraryViewModel.kt
enum class LibraryView { ROOT, SYSTEM, TOPIC, QUICK, ARCHIVED }
data class LibraryUiState(
    val view: LibraryView = LibraryView.ROOT,
    val query: String = "",
    val systems: List<SystemCounts> = emptyList(),
    val topics: List<TopicEntity> = emptyList(),
    val results: List<TopicEntity> = emptyList()  // archived rows get a badge
)
data class TopicFormState(
    val topicId: String? = null,
    val draft: TopicDraft = TopicDraft("", Kind.TOPIC, null, null, null),
    val systems: List<SystemEntity> = emptyList(),
    val parents: List<TopicEntity> = emptyList(),
    val error: InvalidReason? = null,
    val deleteBlocked: DeleteResult.Blocked? = null,
    val finished: Boolean = false
)

class LibraryViewModel(repository: Repository, savedState: SavedStateHandle) : ViewModel() {
    val uiState: StateFlow<LibraryUiState>
    val form: StateFlow<TopicFormState>          // Phase 7
    fun setQuery(query: String)
    fun updateDraft(draft: TopicDraft)           // Phase 7
    fun createSystemInline(name: String)         // Phase 7
    fun save()                                   // Phase 7
    fun deleteTopic()                            // Phase 7
    fun deleteSystem(systemId: String)           // Phase 7
}

// library/TopicDetailViewModel.kt
data class HistoryRow(val date: LocalDate, val stage: Int?, val action: ReviewAction)
sealed interface DetailUiState {
    data object Loading : DetailUiState
    data object Gone : DetailUiState
    data class Content(
        val id: String, val title: String, val path: List<String>,
        val stage: Int,                  // "Stage X/5"
        val nextInDays: Int,             // ASSUMPTION: <= 0 shows "due now"
        val repetitions: Int, val note: String?,
        val linkedQuick: List<TopicEntity>,
        val history: List<HistoryRow>,   // last 10, "Jan 12 · Stage 3 · Done"
        val historyTotal: Int,
        val archived: Boolean, val canReview: Boolean, val canAddSubtopic: Boolean,
        val deleteBlocked: DeleteResult.Blocked?
    ) : DetailUiState
}

class TopicDetailViewModel(repository: Repository, savedState: SavedStateHandle) : ViewModel() {
    val uiState: StateFlow<DetailUiState>
    val pendingUndo: StateFlow<PendingUndo?>
    fun markDone(); fun snooze(by: Snooze); fun resetToStage1()
    fun archive(); fun unarchive(); fun delete(); fun undo()
}

// stats/StatsViewModel.kt
data class StatsUiState(
    val range: StatsRange = StatsRange.WEEK,
    val data: StatsData? = null,
    val detailsExpanded: Boolean = true
)
class StatsViewModel(repository: Repository) : ViewModel() {
    val uiState: StateFlow<StatsUiState>
    fun setRange(range: StatsRange)
    fun toggleDetails()
    fun exportCsv(directory: Uri, resolver: ContentResolver)  // bottom "Export CSV"
}

// settings/SettingsViewModel.kt
enum class SettingsMessage { EXPORTED, IMPORTED, MALFORMED_FILE, EXPORT_FAILED, CLEARED }
data class SettingsUiState(
    val theme: ThemeMode = ThemeMode.DARK,
    val notificationsGranted: Boolean = false,
    val busy: Boolean = false,
    val message: SettingsMessage? = null
)
class SettingsViewModel(repository: Repository) : ViewModel() {
    val uiState: StateFlow<SettingsUiState>
    fun setTheme(mode: ThemeMode)
    fun refreshPermission(granted: Boolean)
    fun exportJson(target: Uri, resolver: ContentResolver)
    fun exportCsv(directory: Uri, resolver: ContentResolver)
    fun importJson(source: Uri, resolver: ContentResolver)  // after confirm
    fun clearAll(typed: String)                             // requires "DELETE"
    fun consumeMessage()
}
```

**Fixed Stats labels**

- Stage bars: `S1 +1d`, `S2 +4d`, `S3 +9d`, `S4 +18d`, `S5 +35d`.
- Forecast: numeric total above each bar; `T+S / Q` breakdown in the subtitle or tooltip.
- Reset-rate caption: `% of reviews at that stage reset back to Stage 1 instead of advancing`.

## 2. Room entities, DAOs and transactions

### Entities (`data/Entities.kt`)

Room annotations cannot declare the spec's `CHECK` constraints. ASSUMPTION: `Repository` and import validation enforce them.

```kotlin
@Entity(tableName = "systems", indices = [Index(value = ["name"], unique = true)])
data class SystemEntity(
    @PrimaryKey val id: String,
    val name: String,
    @ColumnInfo(name = "sort_order") val sortOrder: Int
)

@Entity(
    tableName = "topics",
    foreignKeys = [
        ForeignKey(entity = SystemEntity::class, parentColumns = ["id"],
                   childColumns = ["system_id"], onDelete = ForeignKey.RESTRICT),
        ForeignKey(entity = TopicEntity::class, parentColumns = ["id"],
                   childColumns = ["parent_id"], onDelete = ForeignKey.RESTRICT)
    ],
    indices = [Index("next_due"), Index("parent_id"), Index("system_id")]
)
data class TopicEntity(
    @PrimaryKey val id: String,
    val kind: Kind,
    val title: String,
    @ColumnInfo(name = "system_id") val systemId: String?,
    @ColumnInfo(name = "parent_id") val parentId: String?,
    val note: String?,
    @ColumnInfo(defaultValue = "1") val rung: Int,
    @ColumnInfo(name = "next_due") val nextDue: String,
    @ColumnInfo(name = "archived_at") val archivedAt: Long?,
    @ColumnInfo(name = "created_at") val createdAt: Long
)

@Entity(
    tableName = "reviews",
    foreignKeys = [ForeignKey(entity = TopicEntity::class, parentColumns = ["id"],
                   childColumns = ["topic_id"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("topic_id"), Index("done_at")]
)
data class ReviewEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "topic_id") val topicId: String,
    val action: ReviewAction,
    @ColumnInfo(name = "from_rung") val fromRung: Int?,
    @ColumnInfo(name = "due_date") val dueDate: String,
    @ColumnInfo(name = "done_at") val doneAt: Long
)

@Entity(tableName = "daily_stats")
data class DailyStatEntity(
    @PrimaryKey val date: String,
    val planned: Int,
    val done: Int,
    @ColumnInfo(name = "overdue_end") val overdueEnd: Int,
    @ColumnInfo(name = "new_started") val newStarted: Int
)

@Entity(tableName = "settings")
data class SettingEntity(@PrimaryKey val key: String, val value: String)

data class SystemCounts(val id: String, val name: String,
                        val topics: Int, val subtopics: Int, val quick: Int)
data class RefCounts(val active: Int, val archived: Int)
data class FirstReview(val topicId: String, val firstAt: Long)
```

Settings keys: `schema_version`, `ladder_days` (metadata only), `theme`, `onboarding_done`, `digest_zero_streak`.

### DAOs (`data/Dao.kt`)

Never insert topics with `OnConflictStrategy.REPLACE`: replacing a row deletes it first, which can cascade away its reviews or hit a RESTRICT.

```kotlin
@Dao interface SystemDao {
    @Query("SELECT * FROM systems ORDER BY sort_order")
    fun observeAll(): Flow<List<SystemEntity>>

    @Query("""SELECT s.id AS id, s.name AS name,
        COUNT(CASE WHEN t.kind='TOPIC' AND t.archived_at IS NULL THEN 1 END) AS topics,
        COUNT(CASE WHEN t.kind='SUBTOPIC' AND t.archived_at IS NULL THEN 1 END) AS subtopics,
        COUNT(CASE WHEN t.kind='QUICK' AND t.archived_at IS NULL THEN 1 END) AS quick
        FROM systems s LEFT JOIN topics t ON t.system_id = s.id
        GROUP BY s.id ORDER BY s.sort_order""")
    fun observeCounts(): Flow<List<SystemCounts>>

    @Query("SELECT * FROM systems") suspend fun getAll(): List<SystemEntity>
    @Query("SELECT * FROM systems WHERE name = :name COLLATE NOCASE LIMIT 1")
    suspend fun findByName(name: String): SystemEntity?
    @Query("SELECT COALESCE(MAX(sort_order), 0) FROM systems") suspend fun maxSortOrder(): Int
    @Insert suspend fun insert(system: SystemEntity)
    @Query("DELETE FROM systems WHERE id = :id") suspend fun deleteById(id: String): Int
    @Query("DELETE FROM systems") suspend fun deleteAll()
}

@Dao interface TopicDao {
    @Query("SELECT * FROM topics") fun observeAll(): Flow<List<TopicEntity>>
    @Query("SELECT * FROM topics") suspend fun getAll(): List<TopicEntity>
    @Query("SELECT * FROM topics WHERE id = :id") fun observeById(id: String): Flow<TopicEntity?>
    @Query("SELECT * FROM topics WHERE id = :id") suspend fun getById(id: String): TopicEntity?

    @Query("""SELECT * FROM topics WHERE system_id = :systemId AND kind = 'TOPIC'
        AND (archived_at IS NULL OR EXISTS(SELECT 1 FROM topics c
             WHERE c.parent_id = topics.id AND c.archived_at IS NULL))
        ORDER BY title""")
    fun observeSystemTopics(systemId: String): Flow<List<TopicEntity>>

    @Query("SELECT * FROM topics WHERE parent_id = :parentId AND archived_at IS NULL ORDER BY title")
    fun observeChildren(parentId: String): Flow<List<TopicEntity>>
    @Query("SELECT * FROM topics WHERE kind = 'QUICK' AND archived_at IS NULL ORDER BY title")
    fun observeQuick(): Flow<List<TopicEntity>>
    @Query("SELECT * FROM topics WHERE archived_at IS NOT NULL ORDER BY archived_at DESC")
    fun observeArchived(): Flow<List<TopicEntity>>
    @Query("SELECT * FROM topics WHERE title LIKE '%' || :q || '%' ORDER BY title")
    fun search(q: String): Flow<List<TopicEntity>>

    @Query("""SELECT COUNT(CASE WHEN archived_at IS NULL THEN 1 END) AS active,
        COUNT(archived_at) AS archived FROM topics WHERE system_id = :systemId""")
    suspend fun countBySystem(systemId: String): RefCounts
    @Query("""SELECT COUNT(CASE WHEN archived_at IS NULL THEN 1 END) AS active,
        COUNT(archived_at) AS archived FROM topics WHERE parent_id = :parentId""")
    suspend fun countByParent(parentId: String): RefCounts

    @Insert suspend fun insert(topic: TopicEntity)
    @Update suspend fun update(topic: TopicEntity)
    @Query("UPDATE topics SET rung = :rung, next_due = :nextDue WHERE id = :id")
    suspend fun updateSchedule(id: String, rung: Int, nextDue: String)
    @Query("UPDATE topics SET archived_at = :archivedAt WHERE id = :id")
    suspend fun setArchivedAt(id: String, archivedAt: Long?)
    @Query("UPDATE topics SET system_id = :systemId WHERE parent_id = :parentId AND kind = 'SUBTOPIC'")
    suspend fun moveSubtopics(parentId: String, systemId: String)
    @Query("DELETE FROM topics WHERE id = :id") suspend fun deleteById(id: String): Int
    @Query("DELETE FROM topics WHERE parent_id IS NOT NULL") suspend fun deleteAllChildren()
    @Query("DELETE FROM topics") suspend fun deleteAllRemaining()
}

@Dao interface ReviewDao {
    @Insert suspend fun insert(review: ReviewEntity)
    @Query("DELETE FROM reviews WHERE id = :id") suspend fun deleteById(id: String): Int
    @Query("SELECT EXISTS(SELECT 1 FROM reviews WHERE id = :id)")
    suspend fun exists(id: String): Boolean
    @Query("SELECT * FROM reviews WHERE topic_id = :topicId ORDER BY done_at DESC LIMIT 10")
    fun observeRecent(topicId: String): Flow<List<ReviewEntity>>
    @Query("SELECT COUNT(*) FROM reviews WHERE topic_id = :topicId")
    fun observeTotal(topicId: String): Flow<Int>
    @Query("SELECT COUNT(*) FROM reviews WHERE topic_id = :topicId AND action = 'DONE'")
    fun observeRepetitions(topicId: String): Flow<Int>
    @Query("""SELECT topic_id FROM reviews WHERE action = 'DONE'
        AND done_at >= :from AND done_at < :until ORDER BY done_at""")
    fun observeDoneTopicIds(from: Long, until: Long): Flow<List<String>>
    @Query("SELECT COUNT(*) FROM reviews WHERE action = 'DONE' AND done_at >= :from AND done_at < :until")
    suspend fun countDone(from: Long, until: Long): Int
    @Query("SELECT topic_id AS topicId, MIN(done_at) AS firstAt FROM reviews GROUP BY topic_id")
    suspend fun firstReviews(): List<FirstReview>
    @Query("SELECT * FROM reviews") fun observeAll(): Flow<List<ReviewEntity>>
    @Query("SELECT * FROM reviews") suspend fun getAll(): List<ReviewEntity>
    @Query("DELETE FROM reviews") suspend fun deleteAll()
}

@Dao interface DailyStatDao {
    @Query("SELECT * FROM daily_stats WHERE date = :date")
    suspend fun get(date: String): DailyStatEntity?
    @Query("SELECT * FROM daily_stats WHERE date < :date ORDER BY date DESC LIMIT 1")
    suspend fun latestBefore(date: String): DailyStatEntity?
    @Query("SELECT * FROM daily_stats WHERE date BETWEEN :from AND :to ORDER BY date")
    fun observeRange(from: String, to: String): Flow<List<DailyStatEntity>>
    @Query("SELECT * FROM daily_stats") suspend fun getAll(): List<DailyStatEntity>
    @Upsert suspend fun upsert(stat: DailyStatEntity)
    @Query("DELETE FROM daily_stats") suspend fun deleteAll()
}

@Dao interface SettingDao {
    @Query("SELECT value FROM settings WHERE `key` = :key") fun observe(key: String): Flow<String?>
    @Query("SELECT value FROM settings WHERE `key` = :key") suspend fun get(key: String): String?
    @Query("SELECT * FROM settings") suspend fun getAll(): List<SettingEntity>
    @Upsert suspend fun put(setting: SettingEntity)
    @Query("DELETE FROM settings") suspend fun deleteAll()
}
```

### Transaction boundaries

Each row is exactly one `db.withTransaction { }`. Read state inside it.

| Method | Steps inside the transaction |
|---|---|
| `createSystem` | trim, check duplicate, max sort order, insert |
| `deleteSystem` | `countBySystem`; any reference returns `Blocked`; else delete |
| `createTopic` | validate, `Scheduler.create`, insert |
| `updateTopic` | validate, kind unchanged, keep schedule, update, `moveSubtopics` |
| `deleteTopic` | `countByParent`; any child returns `Blocked`; else delete (reviews cascade), reconcile |
| `markDone` | check eligibility, insert DONE, `updateSchedule`, reconcile |
| `reset` | check, insert RESET, `updateSchedule`, reconcile |
| `snooze` | check eligibility, `updateSchedule` (same rung), no review row |
| `archive` / `unarchive` | `setArchivedAt` only |
| `undo` | staleness check, reverse, reconcile |
| `openDay` | finalise previous row, create today's row if missing |
| `replaceAll` | delete all, then insert all (order below) |
| `clearAll` | delete all, reseed `schema_version` and `ladder_days` |
| `exportSnapshot` | all `getAll` reads, for one consistent snapshot |

The FK RESTRICT rules back up the application guards. Guards count archived rows too.

**Delete order:** reviews, child topics, remaining topics, systems, daily_stats, settings. A single `DELETE FROM topics` can trip the self-referencing RESTRICT.

**Insert order:** systems, topics without a parent, child topics, reviews, daily_stats, settings. Parse and validate the whole file before opening the transaction. Any failure rolls back.

### 5s Undo reconciliation

- The action commits immediately. Undo is a second, compensating transaction.
- The ViewModel holds one `PendingUndo` and clears it after exactly 5000 ms. The snackbar uses `Indefinite` duration and follows that state.
- A newer action replaces the pending one. Leaving the ViewModel or process death makes the action final.

| Token | Valid only if | Reverse |
|---|---|---|
| `Done` | review exists and schedule equals `after` | delete review, restore `before` |
| `Reset` | review exists and schedule equals `after` | delete review, restore `before` |
| `Snoozed` | schedule equals `after` | restore `before` |
| `Archived` | `archived_at` equals `archivedAt` | set null |

A failed check returns `STALE` and changes nothing.

**Reconcile** (private, added in Phase 11, same transaction):

- Recompute today's `done` from DONE rows and `new_started` from first review rows. Never increment blindly.
- ASSUMPTION: raise `planned` if it is below `done + currently due`, so completion cannot exceed 100%.

**`openDay`** (ASSUMPTION): before any action on a new day, set the latest earlier row's `overdue_end` to the items still due on or before that row's date. Then create today's row. Days the app was not opened get no row.

## 3. Navigation routes (`ui/Nav.kt`)

| Destination | Route | Arguments |
|---|---|---|
| Today (tab, start) | `today` | none |
| Library (tab) | `library?view={view}&id={id}` | `view`: String, default `ROOT`; `id`: String?, system or topic id |
| Detail | `detail/{topicId}` | `topicId`: String, required |
| AddEdit | `addedit?topicId={topicId}&kind={kind}&systemId={systemId}&parentId={parentId}` | all String?; `topicId` null means create |
| Stats (tab) | `stats` | none |
| Settings (gear) | `settings?openExport={openExport}` | `openExport`: Boolean, default false |

```kotlin
object Args {
    const val VIEW = "view"
    const val ID = "id"
    const val TOPIC_ID = "topicId"
    const val KIND = "kind"
    const val SYSTEM_ID = "systemId"
    const val PARENT_ID = "parentId"
    const val OPEN_EXPORT = "openExport"
}
object Routes {
    const val TODAY = "today"
    const val STATS = "stats"
    const val LIBRARY = "library?view={view}&id={id}"
    const val DETAIL = "detail/{topicId}"
    const val ADD_EDIT =
        "addedit?topicId={topicId}&kind={kind}&systemId={systemId}&parentId={parentId}"
    const val SETTINGS = "settings?openExport={openExport}"

    fun library(view: LibraryView = LibraryView.ROOT, id: String? = null): String
    fun detail(topicId: String): String
    fun addEdit(topicId: String? = null, kind: Kind? = null,
                systemId: String? = null, parentId: String? = null): String
    fun settings(openExport: Boolean = false): String
}
```

- Archived access from Library and Settings uses `library(LibraryView.ARCHIVED)`.
- The export reminder opens `MainActivity` with Boolean extra `open_export`, which navigates to `settings(openExport = true)`.
- Notification onboarding is a first-launch gate, not a route.

## 4. Per-phase "do not touch" boundaries

**All phases**

- Edit only what the phase owns. Additive edits must not change existing signatures.
- No schema changes after Phase 3. No DI. No features beyond SPEC.md.
- Only `Ladder.kt` holds intervals used for scheduling.
- UI text says `Stage`, never "rung".
- Metrics, charts and warning icons appear only in Stats.
- Every phase must pass `gradle test` and `gradle assembleDebug`.

### P1: Scaffold + CI
- **Owns:** Gradle files (all dependencies for Phases 1–12, including KSP), manifest, icon resources, `RecallApp.kt`, `MainActivity.kt`, `Theme.kt`, `build.yml` (pin the Gradle version).
- **Do not touch:** `data/`, `scheduler/`, `work/`, `export/`, feature screens. No wrapper jar or release signing.

### P2: Scheduler + tests
- **Owns:** `Ladder.kt`, `Scheduler.kt`, `SchedulerTest.kt` (test groups a–i).
- **Do not touch:** Gradle files, manifest, UI. No Android, Room or Robolectric imports.

### P3: Data layer
- **Owns:** `data/*`; repository instance in `RecallApp.kt`; settings seed.
- **Do not touch:** `scheduler/`, tests, `ui/`. Do not copy interval math into `data/`.

### P4: App shell
- **Owns:** `Nav.kt` (placeholders live here), theme switching in `Theme.kt`, `MainActivity.kt`.
- **Do not touch:** `data/`, `scheduler/`, feature screen files.
- **Exception:** Phase 4 creates `library/LibraryViewModel.kt` containing only `enum class LibraryView`, because `Routes.library()` depends on it. Phase 6 adds the state classes and `LibraryViewModel` to that file.

### P5: Today
- **Owns:** `today/*`, `DueRow.kt`, `UndoSnackbar.kt`; swaps the Today placeholder.
- **Do not touch:** `data/`, `scheduler/`, `Theme.kt`, other destinations.
- **Keep:**
  - Flat, unboxed, high-contrast tree. No cards, heavy chrome or extra warning badges.
  - Small uppercase grey system headers, connector guides, indented TOPIC and further indented SUBTOPIC.
  - Separate flat Quick section.
  - Right-side circular checkbox. Done rows at 40%, sorted to bottom, never removed that day.
  - Title tap opens Detail; long-press offers Snooze 1d / Snooze 3d / Reset to Stage 1 / Archive.
  - Empty state has the "Add a topic" button plus secondary overdue text if any.
  - ASSUMPTION: the overdue badge is neutral text, with no icon or red.

### P6: Library
- **Owns:** `LibraryScreen.kt`, `LibraryViewModel.kt`; swaps the Library placeholder.
- **Do not touch:** `data/`, `scheduler/`, `today/`, shared components.
- **Keep:** ASSUMPTION: a parent with subtopics stays visible as a drill-down node; "hidden" applies to scheduling and due lists.

### P7: Add/Edit
- **Owns:** `AddEditScreen.kt`, `ConfirmDialogs.kt`; additive form state in `LibraryViewModel.kt`; swaps the AddEdit placeholder.
- **May edit:** `LibraryScreen.kt` for long-press system delete only (ASSUMPTION: the spec names no UI for it).
- **Do not touch:** `data/`, `scheduler/`, `today/`.

### P8: Topic detail
- **Owns:** `TopicDetailScreen.kt`, `TopicDetailViewModel.kt`; swaps the Detail placeholder.
- **Do not touch:** `LibraryViewModel.kt`, `today/`, `data/`, `scheduler/`. Reuse dialogs and snackbar unchanged.

### P9: Notifications
- **Owns:** `DigestWorker.kt`; `digestCounts`; notification permission in the manifest; onboarding gate and work scheduling in `MainActivity.kt`.
- **May create:** `SettingsScreen.kt` with only the denied banner and onboarding composable (ASSUMPTION: resolves the overlap with Phase 10).
- **Do not touch:** `scheduler/`, entities, DAOs, feature screens other than Settings. No per-topic alerts or exact alarms.

### P10: Export/Import + Settings
- **Owns:** `ExportImport.kt`, `settings/*`, `ExportReminderWorker.kt`; Phase 10 repository methods; FileProvider entry and XML; swaps the Settings placeholder.
- **Do not touch:** schema, `scheduler/`, `DigestWorker.kt`, Today, Library or Detail. Keep the Phase 9 banner and onboarding behavior.

### P11: Stats data
- **Owns:** `openDay`, reconcile, `observeStats` and Stats types in `Repository.kt`.
- **Do not touch:** all `ui/`, `scheduler/`, entities, export format, workers. Action signatures stay the same.

### P12: Stats UI
- **Owns:** `stats/*`, `Charts.kt`; swaps the Stats placeholder.
- **May edit:** `ExportImport.kt` only to expose the existing CSV export to the Stats button.
- **Do not touch:** `data/`, `scheduler/`, `today/`, `library/`, `work/`.
- **Keep:** the fixed Stats labels in section 1, Compose Canvas charts, Details expanded by default, no time-invested metric.

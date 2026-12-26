package com.recall.app.export

import android.content.ClipData
import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import androidx.core.content.FileProvider
import com.recall.app.data.DailyStatEntity
import com.recall.app.data.ExportSnapshot
import com.recall.app.data.ReviewEntity
import com.recall.app.data.SettingEntity
import com.recall.app.data.SystemEntity
import com.recall.app.data.TopicEntity
import com.recall.app.scheduler.Ladder
import com.recall.app.scheduler.ReviewAction
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener

/** Backup format: JSON is complete and importable; CSV is for reading elsewhere. */
object ExportImport {
    private const val SCHEMA_VERSION = 5
    private const val NO_STARTED_V4 = 4 // same as 5 without the three reading fields
    private const val NO_SUBTOPICS_V2 = 2 // same as 3 without parent_id
    private const val NO_QUICK_V3 = 3 // same as 4 without is_quick
    private const val FLAT_V1 = 1 // had kinds and parents, and no Drafts
    private val V1_KINDS = setOf("TOPIC", "SUBTOPIC", "QUICK")
    private const val MAX_IMPORT_BYTES = 20 * 1024 * 1024
    const val JSON_MIME = "application/json"
    private const val CSV_MIME = "text/csv"

    // ---- JSON ----

    fun toJson(snapshot: ExportSnapshot): String = JSONObject()
        .put("schema_version", SCHEMA_VERSION)
        .put("exported_at", Instant.now().toString())
        .put("systems", array(snapshot.systems) {
            JSONObject().put("id", it.id).put("name", it.name).put("sort_order", it.sortOrder)
        })
        .put("topics", array(snapshot.topics) {
            JSONObject()
                .put("id", it.id)
                .put("title", it.title)
                .put("system_id", orNull(it.systemId))
                .put("note", orNull(it.note))
                .put("rung", it.rung)
                .put("next_due", orNull(it.nextDue))
                .put("activated_on", orNull(it.activatedOn))
                .put("archived_at", orNull(it.archivedAt))
                .put("created_at", it.createdAt)
                .put("parent_id", orNull(it.parentId))
                .put("is_quick", it.isQuick)
                .put("started_on", orNull(it.startedOn))
                .put("postponed_until", orNull(it.postponedUntil))
                .put("due_anchor", orNull(it.dueAnchor))
        })
        .put("reviews", array(snapshot.reviews) {
            JSONObject()
                .put("id", it.id)
                .put("topic_id", it.topicId)
                .put("action", it.action.name)
                .put("from_rung", orNull(it.fromRung))
                .put("due_date", it.dueDate)
                .put("done_at", it.doneAt)
        })
        .put("daily_stats", array(snapshot.dailyStats) {
            JSONObject()
                .put("date", it.date)
                .put("planned", it.planned)
                .put("done", it.done)
                .put("overdue_end", it.overdueEnd)
                .put("new_started", it.newStarted)
        })
        .put("settings", array(snapshot.settings) {
            JSONObject().put("key", it.key).put("value", it.value)
        })
        .toString(2)

    /**
     * Parses and fully validates. Throws on any problem, before the database is touched.
     * A version 1 backup is flattened: every item becomes an ordinary topic that keeps its
     * schedule and history, activated on its creation date in [zone].
     */
    fun fromJson(text: String, zone: ZoneId = ZoneId.systemDefault()): ExportSnapshot {
        val tokener = JSONTokener(text.removePrefix("\uFEFF"))
        val root = tokener.nextValue() as? JSONObject
        require(root != null) { "Not a JSON object" }
        require(tokener.nextClean() == '\u0000') { "Unexpected data after JSON" }
        val version = root.long("schema_version")
        require(version in FLAT_V1.toLong()..SCHEMA_VERSION.toLong()) { "Unsupported version" }
        val isV1 = version == FLAT_V1.toLong()
        // Version 1 also wrote parents, but those backups are flattened on purpose.
        val hasSubtopics = version > NO_SUBTOPICS_V2

        val hasQuick = version > NO_QUICK_V3
        val hasStarted = version > NO_STARTED_V4

        val snapshot = ExportSnapshot(
            systems = root.objects("systems") {
                SystemEntity(it.string("id"), it.string("name"), it.int("sort_order"))
            },
            topics = root.objects("topics") {
                val createdAt = it.long("created_at")
                if (isV1) require(it.string("kind") in V1_KINDS) { "Unknown kind" }
                TopicEntity(
                    id = it.string("id"),
                    title = it.string("title"),
                    systemId = it.stringOrNull("system_id"),
                    note = it.stringOrNull("note"),
                    rung = it.int("rung"),
                    nextDue = if (isV1) it.date("next_due") else it.dateOrNull("next_due"),
                    activatedOn = if (isV1) {
                        Instant.ofEpochMilli(createdAt).atZone(zone).toLocalDate().toString()
                    } else {
                        it.dateOrNull("activated_on")
                    },
                    archivedAt = it.longOrNull("archived_at"),
                    createdAt = createdAt,
                    parentId = if (hasSubtopics) it.stringOrNull("parent_id") else null,
                    isQuick = when {
                        isV1 -> it.string("kind") == "QUICK"
                        hasQuick -> it.boolean("is_quick")
                        else -> false
                    },
                    startedOn = if (hasStarted) it.dateOrNull("started_on") else null,
                    postponedUntil = if (hasStarted) it.dateOrNull("postponed_until") else null,
                    dueAnchor = if (hasStarted) it.dateOrNull("due_anchor") else null
                )
            },
            reviews = root.objects("reviews") {
                ReviewEntity(
                    id = it.string("id"),
                    topicId = it.string("topic_id"),
                    action = ReviewAction.valueOf(it.string("action")),
                    fromRung = it.longOrNull("from_rung")?.let(Math::toIntExact),
                    dueDate = it.date("due_date"),
                    doneAt = it.long("done_at")
                )
            },
            dailyStats = root.objects("daily_stats") {
                DailyStatEntity(
                    date = it.date("date"),
                    planned = it.int("planned"),
                    done = it.int("done"),
                    overdueEnd = it.int("overdue_end"),
                    newStarted = it.int("new_started")
                )
            },
            settings = root.objects("settings") {
                SettingEntity(it.string("key"), it.string("value"))
            }
        )
        validate(snapshot)
        // Since version 5 a split topic keeps its dates for its parts.
        return if (hasStarted) snapshot
        else snapshot.copy(topics = withoutContainerDates(snapshot.topics))
    }

    /** Older backups could date a topic that has subtopics. */
    private fun withoutContainerDates(topics: List<TopicEntity>): List<TopicEntity> {
        val containers = topics.mapNotNullTo(HashSet()) { it.parentId }
        return topics.map {
            if (it.id !in containers) it
            else it.copy(activatedOn = null, nextDue = null, rung = Ladder.MIN_RUNG)
        }
    }

    private fun validate(s: ExportSnapshot) {
        fun unique(values: List<String>, what: String) {
            require(values.all { it.isNotBlank() }) { "Blank $what" }
            require(values.size == values.toSet().size) { "Duplicate $what" }
        }
        unique(s.systems.map { it.id }, "system id")
        unique(s.systems.map { it.name }, "system name")
        unique(s.topics.map { it.id }, "topic id")
        unique(s.reviews.map { it.id }, "review id")
        unique(s.dailyStats.map { it.date }, "stats date")
        unique(s.settings.map { it.key }, "setting key")

        val systemIds = s.systems.mapTo(HashSet()) { it.id }
        val topics = s.topics.associateBy { it.id }
        val rungs = Ladder.MIN_RUNG..Ladder.MAX_RUNG

        s.topics.forEach { topic ->
            require(topic.title.isNotBlank()) { "Blank title" }
            require(topic.rung in rungs) { "Stage out of range" }
            require(topic.systemId == null || topic.systemId in systemIds) { "Unknown system" }
            require((topic.nextDue == null) == (topic.activatedOn == null)) {
                "Half-scheduled topic"
            }
            topic.parentId?.let { parentId ->
                require(parentId != topic.id) { "Topic is its own parent" }
                val parent = requireNotNull(topics[parentId]) { "Unknown parent" }
                require(parent.parentId == null) { "Subtopic of a subtopic" }
                require(!parent.isQuick && !topic.isQuick) { "Quick reading in a group" }
            }
        }
        s.reviews.forEach { review ->
            // An unscheduled topic may keep history: it once had, or lost, its subtopics.
            requireNotNull(topics[review.topicId]) { "Review without topic" }
            require(review.fromRung == null || review.fromRung in rungs) { "Stage out of range" }
        }
        s.dailyStats.forEach {
            require(minOf(it.planned, it.done, it.overdueEnd, it.newStarted) >= 0) { "Negative count" }
        }
    }

    private fun <T> array(rows: List<T>, convert: (T) -> JSONObject): JSONArray {
        val out = JSONArray()
        rows.forEach { out.put(convert(it)) }
        return out
    }

    private fun orNull(value: Any?): Any = value ?: JSONObject.NULL

    // org.json silently converts between types, so each getter checks the type itself.
    private fun <T> JSONObject.objects(key: String, convert: (JSONObject) -> T): List<T> {
        val array = requireNotNull(opt(key) as? JSONArray) { "Missing list $key" }
        return (0 until array.length()).map { index ->
            convert(requireNotNull(array.opt(index) as? JSONObject) { "Bad row in $key" })
        }
    }

    private fun JSONObject.string(key: String): String =
        requireNotNull(opt(key) as? String) { "Missing text $key" }

    private fun JSONObject.stringOrNull(key: String): String? =
        if (isNull(key)) null else string(key)

    private fun JSONObject.long(key: String): Long {
        val value = opt(key)
        require(value is Int || value is Long) { "Missing number $key" }
        return (value as Number).toLong()
    }

    private fun JSONObject.longOrNull(key: String): Long? = if (isNull(key)) null else long(key)

    private fun JSONObject.boolean(key: String): Boolean =
        requireNotNull(opt(key) as? Boolean) { "Missing flag $key" }

    private fun JSONObject.int(key: String): Int = Math.toIntExact(long(key))

    private fun JSONObject.date(key: String): String =
        string(key).also { LocalDate.parse(it) }

    private fun JSONObject.dateOrNull(key: String): String? =
        if (isNull(key)) null else date(key)

    // ---- CSV ----

    /** File name to content, in the order systems, topics, reviews. */
    fun toCsv(snapshot: ExportSnapshot): List<Pair<String, String>> = listOf(
        "systems.csv" to csv(
            listOf("id", "name", "sort_order"),
            snapshot.systems.map { listOf(it.id, it.name, it.sortOrder) }
        ),
        "topics.csv" to csv(
            listOf(
                "id", "title", "system_id", "note", "stage", "next_due",
                "activated_on", "archived_at", "created_at", "parent_id", "is_quick",
                "started_on", "postponed_until", "due_anchor"
            ),
            snapshot.topics.map {
                listOf(
                    it.id, it.title, it.systemId, it.note, it.rung, it.nextDue,
                    it.activatedOn, it.archivedAt, it.createdAt, it.parentId, it.isQuick,
                    it.startedOn, it.postponedUntil, it.dueAnchor
                )
            }
        ),
        "reviews.csv" to csv(
            listOf("id", "topic_id", "action", "from_stage", "due_date", "done_at"),
            snapshot.reviews.map {
                listOf(it.id, it.topicId, it.action.name, it.fromRung, it.dueDate, it.doneAt)
            }
        )
    )

    private fun csv(header: List<String>, rows: List<List<Any?>>): String =
        (listOf<List<Any?>>(header) + rows).joinToString(separator = "") { row ->
            row.joinToString(",", postfix = "\r\n") { cell(it) }
        }

    private fun cell(value: Any?): String {
        val text = value?.toString().orEmpty()
        return if (text.any { it == ',' || it == '"' || it == '\n' || it == '\r' }) {
            "\"" + text.replace("\"", "\"\"") + "\""
        } else {
            text
        }
    }

    // ---- Android I/O (call off the main thread) ----

    fun write(resolver: ContentResolver, target: Uri, content: String) {
        // "wt" truncates, so overwriting a longer file leaves no stale tail.
        val stream = resolver.openOutputStream(target, "wt") ?: throw IOException("Cannot write")
        stream.use { it.write(content.toByteArray(Charsets.UTF_8)) }
    }

    fun read(resolver: ContentResolver, source: Uri): String {
        val stream = resolver.openInputStream(source) ?: throw IOException("Cannot read")
        stream.use { input ->
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                out.write(buffer, 0, count)
                if (out.size() > MAX_IMPORT_BYTES) throw IOException("File too large")
            }
            return out.toString("UTF-8")
        }
    }

    /** [directory] is a tree Uri from the folder picker. */
    fun writeCsvToDirectory(resolver: ContentResolver, directory: Uri, snapshot: ExportSnapshot) {
        val parent = DocumentsContract.buildDocumentUriUsingTree(
            directory, DocumentsContract.getTreeDocumentId(directory)
        )
        toCsv(snapshot).forEach { (name, content) ->
            val file = DocumentsContract.createDocument(resolver, parent, CSV_MIME, name)
                ?: throw IOException("Cannot create $name")
            write(resolver, file, content)
        }
    }

    fun jsonShareIntent(context: Context, snapshot: ExportSnapshot): Intent = shareIntent(
        context, JSON_MIME, listOf("recall-backup-${LocalDate.now()}.json" to toJson(snapshot))
    )

    fun csvShareIntent(context: Context, snapshot: ExportSnapshot): Intent =
        shareIntent(context, CSV_MIME, toCsv(snapshot))

    private fun shareIntent(
        context: Context,
        mime: String,
        files: List<Pair<String, String>>
    ): Intent {
        val folder = File(context.cacheDir, "exports").apply { mkdirs() }
        folder.listFiles()?.forEach { it.delete() }
        val uris = ArrayList(files.map { (name, content) ->
            val file = File(folder, name)
            file.writeText(content, Charsets.UTF_8)
            FileProvider.getUriForFile(context, "${context.packageName}.files", file)
        })
        val send = if (uris.size == 1) {
            Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris.first())
        } else {
            Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
        }
        send.type = mime
        // ClipData carries the read grant through the chooser.
        val clip = ClipData.newRawUri("Recall export", uris.first())
        uris.drop(1).forEach { clip.addItem(ClipData.Item(it)) }
        send.clipData = clip
        send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        return Intent.createChooser(send, "Share backup")
    }
}

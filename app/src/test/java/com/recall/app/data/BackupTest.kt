package com.recall.app.data

import com.recall.app.export.ExportImport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class BackupTest {

    private fun topic(id: String, parentId: String? = null) = TopicEntity(
        id = id,
        title = "Topic $id",
        systemId = null,
        note = null,
        rung = 1,
        nextDue = null,
        activatedOn = null,
        archivedAt = null,
        createdAt = 1,
        parentId = parentId
    )

    private fun snapshot(vararg topics: TopicEntity) = ExportSnapshot(
        emptyList(), topics.toList(), emptyList(), emptyList(), emptyList()
    )

    @Test
    fun subtopicLinksSurviveARoundTrip() {
        val original = snapshot(topic("child", parentId = "parent"), topic("parent"))

        val restored = ExportImport.fromJson(ExportImport.toJson(original))

        assertEquals(original, restored)
        assertEquals(listOf("parent", "child"), parentsFirst(restored.topics).map { it.id })
    }

    @Test
    fun versionTwoBackupsStillImport() {
        val text = ExportImport.toJson(snapshot(topic("a")))
            .replace("\"schema_version\": 5", "\"schema_version\": 2")

        assertEquals(snapshot(topic("a")), ExportImport.fromJson(text))
    }

    @Test
    fun readingFieldsAndASplitTopicsDatesSurviveARoundTrip() {
        val parent = topic("parent").copy(activatedOn = "2026-12-01", nextDue = "2026-12-30", rung = 6)
        val started = topic("s").copy(startedOn = "2026-12-02", postponedUntil = "2026-12-03")
        val snoozed = topic("z").copy(
            activatedOn = "2026-12-01", nextDue = "2026-12-09", dueAnchor = "2026-12-05"
        )
        val original = snapshot(parent, topic("child", "parent"), started, snoozed)

        assertEquals(original, ExportImport.fromJson(ExportImport.toJson(original)))
    }

    @Test
    fun quickFlagSurvivesAndOldBackupsClearParentDates() {
        val dated = topic("parent").copy(activatedOn = "2026-12-01", nextDue = "2026-12-30", rung = 3)
        val quick = topic("q").copy(isQuick = true)

        val restored = ExportImport.fromJson(
            ExportImport.toJson(snapshot(dated, topic("child", "parent"), quick))
                .replace("\"schema_version\": 5", "\"schema_version\": 4")
        )

        assertEquals(topic("parent"), restored.topics[0])
        assertEquals(quick, restored.topics[2])
    }

    @Test
    fun badParentLinksAreRejected() {
        val bad = listOf(
            snapshot(topic("a", parentId = "missing")),
            snapshot(topic("a", parentId = "a")),
            snapshot(topic("a"), topic("b", "a"), topic("c", "b")),
            snapshot(topic("a").copy(isQuick = true), topic("b", "a")),
            snapshot(topic("a"), topic("b", "a").copy(isQuick = true))
        )
        bad.forEach {
            assertThrows(IllegalArgumentException::class.java) {
                ExportImport.fromJson(ExportImport.toJson(it))
            }
        }
    }
}

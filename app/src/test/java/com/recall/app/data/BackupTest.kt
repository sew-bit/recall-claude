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
            .replace("\"schema_version\": 3", "\"schema_version\": 2")

        assertEquals(snapshot(topic("a")), ExportImport.fromJson(text))
    }

    @Test
    fun badParentLinksAreRejected() {
        val bad = listOf(
            snapshot(topic("a", parentId = "missing")),
            snapshot(topic("a", parentId = "a")),
            snapshot(topic("a"), topic("b", "a"), topic("c", "b"))
        )
        bad.forEach {
            assertThrows(IllegalArgumentException::class.java) {
                ExportImport.fromJson(ExportImport.toJson(it))
            }
        }
    }
}

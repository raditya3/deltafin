package dev.jdtech.jellyfin.download

import java.io.File
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class DownloadCleanerTest {
    @get:Rule val folder = TemporaryFolder()

    private val known = UUID.randomUUID()
    private val unknown = UUID.randomUUID()

    private fun create(path: String) {
        val file = File(folder.root, path)
        file.parentFile!!.mkdirs()
        file.writeText("content")
    }

    private fun files() =
        folder.root
            .walk()
            .filter { it.isFile }
            .map { it.relativeTo(folder.root).invariantSeparatorsPath }
            .toSet()

    @Test
    fun `deletes all files of an unknown video`() {
        val expected = setOf("$known.source", "$known.source.subtitle", "$known.other.download")
        expected.forEach(::create)
        listOf("", ".download", ".index", ".index.part", ".subtitle", ".subtitle.download")
            .forEach { create("$unknown.source$it") }
        create("$known.removed.download")

        deleteUnknownVideoFiles(folder.root) { itemId, sourceId ->
            itemId == known && sourceId != "removed"
        }

        assertEquals(expected, files())
    }

    @Test
    fun `never deletes files with another name`() {
        val expected =
            setOf("video.mkv", "1-1-1-1-1.source", "$unknown", "$unknown..download", ".nomedia")
        expected.forEach(::create)
        create("$unknown.directory/file")

        deleteUnknownVideoFiles(folder.root) { _, _ -> false }

        assertEquals(expected + "$unknown.directory/file", files())
    }

    @Test
    fun `deletes images of unknown items and partial files`() {
        create("$known/primary")
        create("$known/backdrop.download")
        create("$known/source/0")
        create("$known/source/1.download")
        create("$unknown/primary")
        create("$unknown/source/0")
        create("other/file.download")

        deleteUnknownItemFiles(folder.root) { it == known }

        assertEquals(setOf("$known/primary", "$known/source/0", "other/file.download"), files())
    }

    @Test
    fun `ignores a missing directory`() {
        val directory = File(folder.root, "missing")
        deleteUnknownVideoFiles(directory) { _, _ -> false }
        deleteUnknownItemFiles(directory) { false }
    }
}

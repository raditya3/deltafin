package dev.jdtech.jellyfin.download

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MediaIndexTest {
    private val total = 1_000_000_000L

    private fun find(vararg parts: ByteArray, totalBytes: Long = total): Long? {
        val output = ByteArrayOutputStream()
        parts.forEach { output.write(it) }
        return MediaIndex.findStart(output.toByteArray().copyOf(MediaIndex.HEAD_SIZE), totalBytes)
    }

    private fun box(type: String, size: Int) =
        ByteBuffer.allocate(8).putInt(size).put(type.toByteArray()).array()

    private fun fullBox(type: String, size: Int) = box(type, size) + ByteArray(size - 8)

    private fun element(id: Long, vararg children: ByteArray): ByteArray {
        val data = children.fold(ByteArray(0)) { all, child -> all + child }
        return idBytes(id) + ByteBuffer.allocate(4).putInt(0x10000000 or data.size).array() + data
    }

    private fun idBytes(id: Long) =
        ByteBuffer.allocate(8).putLong(id).array().dropWhile { it == 0.toByte() }.toByteArray()

    private fun seek(id: Long, position: Long) =
        element(
            0x4DBB,
            element(0x53AB, idBytes(id)),
            element(0x53AC, ByteBuffer.allocate(8).putLong(position).array()),
        )

    private val ebmlHeader = element(0x1A45DFA3, ByteArray(20))
    private val unknownSizeSegment = idBytes(0x18538067) + byteArrayOf(1) + ByteArray(7) { -1 }

    @Test
    fun `finds the index after the media data of an MP4`() {
        assertEquals(
            900_000_024L,
            find(fullBox("ftyp", 24), box("mdat", 900_000_000), totalBytes = 905_000_000),
        )
    }

    @Test
    fun `supports MP4 files that are larger than 4 GB`() {
        val size = 6_000_000_000L
        val mdat = box("mdat", 1) + ByteBuffer.allocate(8).putLong(size).array()
        assertEquals(
            size + 32,
            find(fullBox("ftyp", 24), fullBox("free", 8), mdat, totalBytes = size + 5_000_000),
        )
    }

    @Test
    fun `an MP4 with the index at the beginning needs nothing else`() {
        assertNull(find(fullBox("ftyp", 24), box("moov", 3_000_000)))
    }

    @Test
    fun `finds the index of a Matroska file`() {
        val seekHead = element(0x114D9B74, seek(0x1549A966, 300), seek(0x1C53BB6B, 990_000_000))
        val start = ebmlHeader.size + unknownSizeSegment.size
        assertEquals(990_000_000L + start, find(ebmlHeader, unknownSizeSegment, seekHead))
        // There can be an empty space before it
        val void = element(0xEC, ByteArray(100))
        assertEquals(990_000_000L + start, find(ebmlHeader, unknownSizeSegment, void, seekHead))
    }

    @Test
    fun `a Matroska file without an index needs nothing else`() {
        val seekHead = element(0x114D9B74, seek(0x1549A966, 300))
        val cluster = element(0x1F43B675, ByteArray(50))
        assertNull(find(ebmlHeader, unknownSizeSegment, seekHead, cluster))
        assertNull(find(ebmlHeader, unknownSizeSegment, cluster, seekHead))
    }

    @Test
    fun `ignores positions that can't be correct`() {
        val outside = element(0x114D9B74, seek(0x1C53BB6B, total + 1))
        assertNull(find(ebmlHeader, unknownSizeSegment, outside))
        val tooLarge = element(0x114D9B74, seek(0x1C53BB6B, total / 2))
        assertNull(find(ebmlHeader, unknownSizeSegment, tooLarge))
        assertNull(find(fullBox("ftyp", 24), box("mdat", 900_000_000), totalBytes = 900_000_024))
        assertNull(find(fullBox("ftyp", 24), box("mdat", 3)))
    }

    @Test
    fun `never fails for unknown or damaged files`() {
        assertNull(MediaIndex.findStart(ByteArray(0), total))
        assertNull(MediaIndex.findStart(ByteArray(MediaIndex.HEAD_SIZE), total))
        val seekHead = element(0x114D9B74, seek(0x1C53BB6B, 990_000_000))
        val valid = ebmlHeader + unknownSizeSegment + seekHead
        for (size in valid.indices) MediaIndex.findStart(valid.copyOf(size), total)
        val random = Random(1)
        repeat(20_000) {
            val damaged = valid.copyOf()
            repeat(3) { damaged[random.nextInt(damaged.size)] = random.nextInt().toByte() }
            MediaIndex.findStart(damaged, total)
            MediaIndex.findStart(random.nextBytes(200), total)
        }
    }
}

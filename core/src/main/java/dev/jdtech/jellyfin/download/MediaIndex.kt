package dev.jdtech.jellyfin.download

import java.nio.ByteBuffer

/**
 * Finds the index of a video, which is necessary to play or seek in a file that is not completely
 * downloaded yet. Most files have it at the end.
 */
object MediaIndex {
    /** The amount of bytes from the beginning of the file that are needed by [findStart]. */
    const val HEAD_SIZE = 64 * 1024

    private const val MAX_INDEX_SIZE = 64L * 1024 * 1024

    private const val EBML_HEADER = 0x1A45DFA3L
    private const val SEGMENT = 0x18538067L
    private const val SEEK_HEAD = 0x114D9B74L
    private const val SEEK = 0x4DBBL
    private const val SEEK_ID = 0x53ABL
    private const val SEEK_POSITION = 0x53ACL
    private const val CUES = 0x1C53BB6BL
    private const val CLUSTER = 0x1F43B675L

    /**
     * Returns where the index starts, everything from there to the end belongs to it. Null when it
     * is at the beginning, or when the type of the file is not supported.
     */
    fun findStart(head: ByteArray, totalBytes: Long): Long? {
        val start =
            try {
                findMp4Index(head) ?: findMatroskaIndex(head)
            } catch (_: IndexOutOfBoundsException) {
                null
            }
        return start?.takeIf { it in head.size..<totalBytes && totalBytes - it <= MAX_INDEX_SIZE }
    }

    /** The "moov" box comes after the media data, unless the file is optimized for streaming. */
    private fun findMp4Index(head: ByteArray): Long? {
        val buffer = ByteBuffer.wrap(head)
        var position = 0L
        while (position + 16 <= head.size) {
            val offset = position.toInt()
            val type = String(head, offset + 4, 4, Charsets.ISO_8859_1)
            if (position == 0L && type != "ftyp") return null
            val size =
                when (val size = buffer.getInt(offset).toLong() and 0xFFFFFFFFL) {
                    0L -> return null
                    1L -> buffer.getLong(offset + 8)
                    else -> size
                }
            if (size < 8) return null
            when (type) {
                "moov" -> return null
                "mdat" -> return position + size
            }
            position += size
        }
        return null
    }

    /** The position of the "Cues" is stored at the beginning, relative to the segment. */
    private fun findMatroskaIndex(head: ByteArray): Long? {
        val header = readElement(head, 0) ?: return null
        if (header.id != EBML_HEADER) return null
        val segment = readElement(head, header.end) ?: return null
        if (segment.id != SEGMENT) return null

        var position = segment.dataStart
        while (true) {
            val element = readElement(head, position) ?: return null
            when (element.id) {
                CUES,
                CLUSTER -> return null
                SEEK_HEAD ->
                    findCues(head, element)?.let {
                        return segment.dataStart + it
                    }
            }
            position = element.end
        }
    }

    private fun findCues(head: ByteArray, seekHead: Element): Long? {
        for (seek in readChildren(head, seekHead)) {
            if (seek.id != SEEK) continue
            val children = readChildren(head, seek)
            val id = children.firstOrNull { it.id == SEEK_ID }?.let { readNumber(head, it) }
            if (id != CUES) continue
            return children.firstOrNull { it.id == SEEK_POSITION }?.let { readNumber(head, it) }
        }
        return null
    }

    private class Element(val id: Long, val dataStart: Long, val size: Long) {
        val end
            get() = dataStart + size
    }

    private fun readChildren(head: ByteArray, parent: Element): List<Element> = buildList {
        var position = parent.dataStart
        while (position < parent.end) {
            val element = readElement(head, position) ?: break
            add(element)
            position = element.end
        }
    }

    /** Returns null when the element does not start within [head]. */
    private fun readElement(head: ByteArray, position: Long): Element? {
        if (position < 0 || position >= head.size) return null
        val idLength = readVariableLength(head, position)
        val id = readBytes(head, position, idLength)
        val sizePosition = position + idLength
        val sizeLength = readVariableLength(head, sizePosition)
        val maxSize = (1L shl (7 * sizeLength)) - 1
        val size = readBytes(head, sizePosition, sizeLength) and maxSize
        // All bits are set when the size is unknown, which is only used for elements at the end
        return Element(
            id = id,
            dataStart = sizePosition + sizeLength,
            size = if (size == maxSize) Long.MAX_VALUE / 2 else size,
        )
    }

    /** The amount of leading zeros is the amount of bytes that follow. */
    private fun readVariableLength(head: ByteArray, position: Long): Int {
        val first = head[position.toInt()].toInt() and 0xFF
        if (first == 0) throw IndexOutOfBoundsException()
        return first.countLeadingZeroBits() - 24 + 1
    }

    private fun readNumber(head: ByteArray, element: Element): Long {
        if (element.size !in 1..8) throw IndexOutOfBoundsException()
        return readBytes(head, element.dataStart, element.size.toInt())
    }

    private fun readBytes(head: ByteArray, position: Long, length: Int): Long {
        var value = 0L
        for (index in 0 until length) {
            value = (value shl 8) or (head[position.toInt() + index].toLong() and 0xFF)
        }
        return value
    }
}

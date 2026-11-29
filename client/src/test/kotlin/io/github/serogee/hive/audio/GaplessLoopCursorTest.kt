package io.github.serogee.hive.audio

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals

class GaplessLoopCursorTest {
    @Test
    fun `cursor wraps seamlessly across frame boundaries without silence or drift`() {
        // 3 stereo 16-bit frames (12 bytes total)
        val pcm = byteArrayOf(1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12)
        val cursor = PcmLoopCursor(pcm, frameSize = 4)

        val first = ByteArray(8)
        assertEquals(8, cursor.fillChunk(first))
        assertContentEquals(byteArrayOf(1, 2, 3, 4, 5, 6, 7, 8), first)

        // Next 8-byte chunk crosses the loop seam: frame 3 followed immediately by frame 1.
        val second = ByteArray(8)
        assertEquals(8, cursor.fillChunk(second))
        assertContentEquals(byteArrayOf(9, 10, 11, 12, 1, 2, 3, 4), second)

        val third = ByteArray(8)
        assertEquals(8, cursor.fillChunk(third))
        assertContentEquals(byteArrayOf(5, 6, 7, 8, 9, 10, 11, 12), third)
        assertEquals(0, cursor.byteOffset)
    }

    @Test
    fun `cursor ignores trailing incomplete frame bytes and handles chunks larger than the loop`() {
        // 2 complete 4-byte frames + 2 stray bytes
        val pcm = byteArrayOf(1, 2, 3, 4, 5, 6, 7, 8, 99, 100)
        val cursor = PcmLoopCursor(pcm, frameSize = 4)

        val chunk = ByteArray(14) // Truncates to 12 bytes (3 frames)
        assertEquals(12, cursor.fillChunk(chunk))
        assertContentEquals(byteArrayOf(1, 2, 3, 4, 5, 6, 7, 8, 1, 2, 3, 4), chunk.copyOf(12))
    }

    @Test
    fun `empty pcm returns zero bytes`() {
        val cursor = PcmLoopCursor(ByteArray(0), frameSize = 4)
        assertEquals(0, cursor.fillChunk(ByteArray(16)))
    }
}

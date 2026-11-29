package io.github.serogee.hive.ui.rooms

import com.google.zxing.BinaryBitmap
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.BitMatrix
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import io.github.serogee.hive.core.api.JoinLink
import io.github.serogee.hive.core.api.RoomSummary
import io.github.serogee.hive.core.model.AdmissionPolicy
import io.github.serogee.hive.core.model.RoomId
import io.github.serogee.hive.core.model.RoomMode
import io.github.serogee.hive.core.model.RoomStatus
import kotlin.test.Test
import kotlin.test.assertEquals

class QrCodeTest {
    /** Reads [matrix] as a camera would read a picture of it, with each module 4 pixels wide. */
    private fun decode(matrix: BitMatrix): String {
        val scale = 4
        val width = matrix.width * scale
        val height = matrix.height * scale
        val pixels = IntArray(width * height) { index ->
            val x = (index % width) / scale
            val y = (index / width) / scale
            if (matrix[x, y]) 0xFF000000.toInt() else 0xFFFFFFFF.toInt()
        }
        val bitmap = BinaryBitmap(HybridBinarizer(RGBLuminanceSource(width, height, pixels)))
        return QRCodeReader().decode(bitmap).text
    }

    private fun room(acceptsAccounts: Boolean) = RoomSummary(
        id = RoomId("room-1"),
        code = "NETDSC",
        title = "Quiz",
        hostName = "Sam",
        mode = RoomMode.DISCUSSION,
        admission = AdmissionPolicy.EVERYONE,
        status = RoomStatus.LOBBY,
        questionCount = 6,
        acceptsAccounts = acceptsAccounts,
    )

    @Test
    fun aGeneratedCodeDecodesToTheSameLink() {
        listOf(JoinLink("NETDSC"), JoinLink("NETDSC", "192.168.43.1:8090")).forEach { link ->
            val text = decode(qrMatrix(link.toString()))
            assertEquals(link.toString(), text)
            assertEquals(link, JoinLink.parse(text))
        }
    }

    @Test
    fun anOnlineLobbyPutsOnlyTheCodeInTheLink() {
        assertEquals(JoinLink("NETDSC"), lobbyJoinLink(room(acceptsAccounts = true), listOf("http://192.168.43.1:8090")))
    }

    @Test
    fun aLobbyOnThisPhoneAddsTheFirstPrivateAddress() {
        val addresses = listOf("http://100.64.0.2:8090", "http://192.168.43.1:8090", "http://10.0.0.4:8090")
        assertEquals(JoinLink("NETDSC", "192.168.43.1:8090"), lobbyJoinLink(room(acceptsAccounts = false), addresses))
        assertEquals(JoinLink("NETDSC"), lobbyJoinLink(room(acceptsAccounts = false), emptyList()))
    }
}

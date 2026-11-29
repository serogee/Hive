package io.github.serogee.hive.ui.rooms

import android.app.Activity
import android.view.WindowManager
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.common.BitMatrix
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import io.github.serogee.hive.core.api.JoinLink
import io.github.serogee.hive.core.api.RoomSummary
import io.github.serogee.hive.ui.common.HiveIconButton
import io.github.serogee.hive.ui.theme.Graphite

/**
 * The QR code for [text]. ZXing adds the quiet zone around it. The code is dark on white in both themes,
 * because cameras read light modules on a dark background poorly.
 */
fun qrMatrix(text: String): BitMatrix = QRCodeWriter().encode(
    text,
    BarcodeFormat.QR_CODE,
    0,
    0,
    mapOf(EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M, EncodeHintType.MARGIN to 2),
)

/**
 * The link for the lobby of [room]. A session on this phone adds the first address that Players can
 * use, so that a phone that does not find the session nearby still reaches it. An online session has
 * only the code.
 */
fun lobbyJoinLink(room: RoomSummary, playerAddresses: List<String>): JoinLink? {
    val host = if (room.acceptsAccounts) {
        null
    } else {
        playerAddresses.map { it.removePrefix("http://") }.firstOrNull(JoinLink::validHost)
    }
    return JoinLink.of(room.code, host)
}

@Composable
fun QrCodeImage(link: JoinLink, modifier: Modifier = Modifier) {
    val matrix = remember(link) { qrMatrix(link.toString()) }
    Canvas(
        modifier
            .aspectRatio(1f)
            .background(Color.White)
            .semantics { contentDescription = "QR code to join session ${link.code}" },
    ) {
        val cell = size.width / matrix.width
        for (y in 0 until matrix.height) {
            for (x in 0 until matrix.width) {
                if (matrix[x, y]) {
                    // A little overlap keeps thin gaps from showing between modules.
                    drawRect(Graphite, Offset(x * cell, y * cell), Size(cell + 0.5f, cell + 0.5f))
                }
            }
        }
    }
}

/** The QR tile in the lobby's Room Code card. Tapping it shows the code full screen. */
@Composable
fun QrTile(link: JoinLink, onOpen: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClickLabel = "Show the QR code full screen", role = Role.Button, onClick = onOpen),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        QrCodeImage(link, Modifier.size(96.dp))
        Text(
            "Players can scan this code with Hive or their camera. Tap it to show it larger.",
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.weight(1f),
        )
    }
}

/** The QR code full screen, for a room of Players. The screen stays on while it is open. */
@Composable
fun QrFullScreen(link: JoinLink, playerCount: String, onClose: () -> Unit) {
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        KeepScreenOn()
        Column(
            Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .systemBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(Modifier.fillMaxWidth()) {
                HiveIconButton(Icons.Outlined.Close, "Close", onClose, Modifier.align(Alignment.CenterEnd))
            }
            Spacer(Modifier.height(16.dp))
            Text("Scan to join", style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
            Spacer(Modifier.height(16.dp))
            QrCodeImage(link, Modifier.fillMaxWidth().widthIn(max = 420.dp))
            Spacer(Modifier.height(16.dp))
            Text(link.code, style = MaterialTheme.typography.displayMedium, textAlign = TextAlign.Center)
            Text(playerCount, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** Keeps the screen on while this is in the composition, in a dialog or in the activity. */
@Composable
private fun KeepScreenOn() {
    val view = LocalView.current
    val activity = LocalContext.current as? Activity
    DisposableEffect(view) {
        val window = (view.parent as? DialogWindowProvider)?.window ?: activity?.window
        window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        view.keepScreenOn = true
        onDispose {
            view.keepScreenOn = false
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }
}

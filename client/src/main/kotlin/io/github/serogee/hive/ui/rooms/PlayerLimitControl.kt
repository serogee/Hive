package io.github.serogee.hive.ui.rooms

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import io.github.serogee.hive.core.engine.PlayerLimit
import io.github.serogee.hive.ui.common.Caption
import io.github.serogee.hive.ui.common.ErrorText
import io.github.serogee.hive.ui.common.HiveIconButton
import io.github.serogee.hive.ui.common.HiveTextField

/** The Player limit that the Host typed: null for no limit, or the number when it fits. */
internal sealed interface PlayerLimitInput {
    data object None : PlayerLimitInput

    data class Limit(val players: Int) : PlayerLimitInput

    data object Invalid : PlayerLimitInput

    companion object {
        fun of(limited: Boolean, typed: String): PlayerLimitInput = when {
            !limited -> None
            else -> typed.toIntOrNull()?.takeIf { it in PlayerLimit.MIN..PlayerLimit.MAX }?.let(::Limit) ?: Invalid
        }
    }
}

/** Why a phone-hosted session may hold fewer Players than its limit. */
const val HOTSPOT_LIMIT_NOTE = "Phone hotspots often allow only about 10 devices. On shared Wi-Fi, the router sets the limit."

/**
 * "No limit" or "Set a limit", with a number from 2 to 500 and buttons to step it. [onPhone] adds the
 * hotspot note, because a phone's hotspot often holds fewer devices than the limit.
 */
@Composable
internal fun PlayerLimitControl(
    limited: Boolean,
    onLimitedChange: (Boolean) -> Unit,
    typed: String,
    onTypedChange: (String) -> Unit,
    onPhone: Boolean,
) {
    Caption("Player limit")
    Choice("No limit", selected = !limited) { onLimitedChange(false) }
    Choice("Set a limit", selected = limited) { onLimitedChange(true) }
    if (limited) {
        val number = typed.toIntOrNull()
        fun step(by: Int) = onTypedChange(((number ?: PlayerLimit.MIN) + by).coerceIn(PlayerLimit.MIN, PlayerLimit.MAX).toString())
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            HiveIconButton(Icons.Outlined.Remove, "Fewer Players", onClick = { step(-1) })
            HiveTextField(
                value = typed,
                onValueChange = { onTypedChange(it.filter(Char::isDigit).take(3)) },
                modifier = Modifier.weight(1f),
                label = "Players",
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            )
            HiveIconButton(Icons.Outlined.Add, "More Players", onClick = { step(1) })
        }
        if (PlayerLimitInput.of(limited, typed) == PlayerLimitInput.Invalid) {
            ErrorText("Enter a number from ${PlayerLimit.MIN} to ${PlayerLimit.MAX}.")
        }
    }
    if (onPhone) {
        Text(HOTSPOT_LIMIT_NOTE, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** "8 of 30 Players" with a limit, or "8 Players" without one. */
internal fun playerCountLabel(players: Int, limit: Int?): String {
    val noun = if ((limit ?: players) == 1) "Player" else "Players"
    return if (limit != null) "$players of $limit $noun" else "$players $noun"
}

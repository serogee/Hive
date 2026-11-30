package io.github.serogee.hive.ui.welcome

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.serogee.hive.core.engine.DisplayNames
import io.github.serogee.hive.core.model.BeeAvatar
import io.github.serogee.hive.ui.common.BeeLogo
import io.github.serogee.hive.ui.common.Caption
import io.github.serogee.hive.ui.common.GoogleSignIn
import io.github.serogee.hive.ui.common.HexBeeAvatar
import io.github.serogee.hive.ui.common.HiveButton
import io.github.serogee.hive.ui.common.HiveButtonStyle
import io.github.serogee.hive.ui.common.HiveIconButton
import io.github.serogee.hive.ui.common.HiveTextButton
import io.github.serogee.hive.ui.common.HiveTextField
import io.github.serogee.hive.ui.common.LocalAppContainer
import io.github.serogee.hive.ui.common.Page
import io.github.serogee.hive.ui.theme.hiveColors
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

private enum class WelcomeStep {
    CHOICE,
    MEET_BEE,
}

@Composable
fun WelcomeScreen(
    onContinue: () -> Unit,
    onCustomizeBee: () -> Unit = onContinue,
) {
    val container = LocalAppContainer.current
    val scope = rememberCoroutineScope()
    val session by container.session.collectAsStateWithLifecycle()
    val savedProfile by container.accountProfile.collectAsStateWithLifecycle()

    var step by rememberSaveable { mutableStateOf(WelcomeStep.CHOICE) }
    var nameInput by rememberSaveable { mutableStateOf("") }
    var saving by remember { mutableStateOf(false) }

    val signedInAccount = session?.account
    val effectiveName = DisplayNames.normalize(nameInput) ?: signedInAccount?.displayName ?: "Guest"
    val previewAvatar = remember(effectiveName, signedInAccount, savedProfile) {
        val synced = signedInAccount?.let { account ->
            savedProfile?.takeIf { it.accountId == account.id.value }?.avatar ?: account.avatar
        }
        synced ?: BeeAvatar.fromName(effectiveName)
    }

    val persistName: suspend () -> Unit = {
        val normalized = DisplayNames.normalize(nameInput)
        val account = signedInAccount
        if (account != null) {
            if (normalized != null && normalized != account.displayName) {
                container.profiles.rename(account.id.value, normalized)
            }
        } else if (normalized != null) {
            container.preferences.setPreferredName(normalized)
        }
    }

    // Leaves only after the choice is saved, because leaving cancels this screen's work.
    val finishToHome: (saveName: Boolean) -> Unit = { saveName ->
        if (!saving) {
            saving = true
            scope.launch {
                if (saveName) persistName()
                container.preferences.completeOnboarding()
                onContinue()
            }
        }
    }

    val openCustomizer: () -> Unit = {
        if (!saving) {
            saving = true
            scope.launch {
                persistName()
                saving = false
                onCustomizeBee()
            }
        }
    }

    when (step) {
        WelcomeStep.CHOICE -> {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.background),
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 32.dp, vertical = 32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    BeeLogo(size = 200.dp, onGraphite = MaterialTheme.hiveColors.isDark)
                    Spacer(Modifier.height(56.dp))
                    GoogleSignIn(
                        enabled = !saving,
                        onSignedIn = {
                            scope.launch {
                                val current = container.auth.session.first()?.account
                                nameInput = current?.displayName.orEmpty()
                                step = WelcomeStep.MEET_BEE
                            }
                        },
                    )
                    Spacer(Modifier.height(16.dp))
                    HiveButton(
                        text = "Use Hive without an account",
                        onClick = {
                            nameInput = ""
                            step = WelcomeStep.MEET_BEE
                        },
                        enabled = !saving,
                        modifier = Modifier.fillMaxWidth(),
                        style = HiveButtonStyle.SECONDARY,
                    )
                }
            }
        }

        WelcomeStep.MEET_BEE -> {
            Page(
                title = if (signedInAccount != null) "Meet Your Bee" else "Choose Your Name",
                leading = if (signedInAccount == null) {
                    { HiveIconButton(Icons.AutoMirrored.Outlined.ArrowBack, "Back", onClick = { step = WelcomeStep.CHOICE }) }
                } else {
                    null
                },
                action = {
                    HiveTextButton(
                        text = "Skip",
                        onClick = { finishToHome(false) },
                        enabled = !saving,
                    )
                },
                imeAware = true,
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    HexBeeAvatar(
                        avatar = previewAvatar,
                        size = 116.dp,
                        withShadow = true,
                        contentDescription = "Your generated bee avatar",
                    )
                    Caption(
                        text = if (signedInAccount?.avatar != null || savedProfile?.avatar != null) {
                            "Your synced bee is ready"
                        } else {
                            "Generated from \"$effectiveName\""
                        },
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Text(
                        text = if (signedInAccount != null) {
                            "Other players see this name and bee in sessions. You can customize your bee now or later in Account."
                        } else {
                            "Used when you host or join sessions. You can customize your bee now or later in Account."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                }

                HiveTextField(
                    value = nameInput,
                    onValueChange = { nameInput = it.take(DisplayNames.MAX_LENGTH) },
                    label = if (signedInAccount != null) "Display name" else "Your name (optional)",
                    placeholder = "e.g. Alex",
                )

                Spacer(Modifier.height(8.dp))

                HiveButton(
                    text = "Customize bee",
                    onClick = openCustomizer,
                    enabled = !saving,
                    modifier = Modifier.fillMaxWidth(),
                    style = HiveButtonStyle.SECONDARY,
                )

                HiveButton(
                    text = "Continue as $effectiveName",
                    onClick = { finishToHome(true) },
                    enabled = !saving,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

package io.github.serogee.hive

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.serogee.hive.core.api.JoinLink
import io.github.serogee.hive.ui.HiveApp
import io.github.serogee.hive.ui.common.AnswerInput
import io.github.serogee.hive.ui.common.ChoiceLayout
import io.github.serogee.hive.ui.common.LocalAnswerInput
import io.github.serogee.hive.ui.common.LocalAppContainer
import io.github.serogee.hive.ui.common.LocalChoiceLayout
import io.github.serogee.hive.ui.theme.AnswerColorChoice
import io.github.serogee.hive.ui.theme.HiveTheme
import io.github.serogee.hive.ui.theme.ThemePreference
import io.github.serogee.hive.ui.theme.isDark
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    /** A `hive://join` link that opened the app and that the app has not opened yet. */
    private val pendingJoin = MutableStateFlow<JoinLink?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // After a rotation, the link was already opened.
        if (savedInstanceState == null) readJoinLink(intent)
        enableEdgeToEdge()
        val container = (application as HiveApplication).container
        // Serve rooms that this phone was hosting before the app closed.
        lifecycleScope.launch {
            container.rooms.resumeLocalHosting()
        }
        setContent {
            val theme by container.preferences.theme.collectAsStateWithLifecycle(ThemePreference.SYSTEM)
            val answerColors by container.preferences.answerColors.collectAsStateWithLifecycle(AnswerColorChoice.APP_HONEY)
            val answerInput by container.preferences.answerInput.collectAsStateWithLifecycle(AnswerInput.CONFIRM)
            val choiceLayout by container.preferences.choiceLayout.collectAsStateWithLifecycle(ChoiceLayout.STACKED)
            val join by pendingJoin.collectAsStateWithLifecycle()
            val dark = theme.isDark()
            // The status bar icons follow the app's theme, which can differ from the phone's.
            DisposableEffect(dark) {
                val style = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { dark }
                enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
                onDispose {}
            }
            CompositionLocalProvider(
                LocalAppContainer provides container,
                LocalAnswerInput provides answerInput,
                LocalChoiceLayout provides choiceLayout,
            ) {
                HiveTheme(theme, answerColors) {
                    HiveApp(pendingJoin = join, onJoinHandled = { pendingJoin.value = null })
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        readJoinLink(intent)
    }

    /** Reads a link from the phone's camera app or another app. Anything that is not a Hive join link is ignored. */
    private fun readJoinLink(intent: Intent?) {
        if (intent?.action != Intent.ACTION_VIEW) return
        pendingJoin.value = intent.dataString?.let(JoinLink::parse) ?: return
    }
}

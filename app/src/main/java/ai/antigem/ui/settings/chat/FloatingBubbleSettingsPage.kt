package ai.antigem.ui.settings.chat

import ai.antigem.i18n.L
import ai.antigem.ui.bubble.FloatingBubbleManager
import ai.antigem.ui.settings.SettingsSection
import ai.antigem.ui.settings.components.SettingsCardRow
import ai.antigem.ui.settings.components.SettingsRule
import ai.antigem.ui.settings.components.SettingsSwitch
import ai.antigem.ui.settings.components.SettingsGap
import ai.antigem.ui.settings.components.settingsScroll
import ai.antigem.ui.settings.search.SearchableSetting
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.provider.Settings
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver

@Composable
internal fun FloatingBubbleSettingsPage(
    enabled: Boolean,
    autoShow: Boolean,
    onEnabledChange: (Boolean) -> Unit,
    onAutoShowChange: (Boolean) -> Unit
) {
    val context = LocalContext.current
    var allowed by remember { mutableStateOf(Settings.canDrawOverlays(context)) }
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) allowed = Settings.canDrawOverlays(context)
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }

    Column(
        Modifier
            .fillMaxSize()
            .settingsScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(SettingsGap)
    ) {
        SettingsCardRow {
            SearchableSetting(
                SettingsSection.FLOATING_BUBBLE,
                L.settings.bubble.enable,
                hint = L.settings.bubble.enableHint,
                keywords = "floating bubble overlay chat heads keep running"
            ) {
                SettingsSwitch(
                    L.settings.bubble.enable,
                    enabled,
                    { value ->
                        if (value && !Settings.canDrawOverlays(context)) {
                            FloatingBubbleManager.openOverlaySettings(context)
                        }
                        onEnabledChange(value)
                    },
                    hint = L.settings.bubble.enableHint
                )
            }
            SettingsRule()
            SearchableSetting(
                SettingsSection.FLOATING_BUBBLE,
                L.settings.bubble.autoShow,
                hint = L.settings.bubble.autoShowHint,
                keywords = "floating bubble minimize background automatic"
            ) {
                SettingsSwitch(
                    L.settings.bubble.autoShow,
                    autoShow,
                    onAutoShowChange,
                    enabled = enabled,
                    hint = L.settings.bubble.autoShowHint
                )
            }
        }

        SettingsCardRow {
            SearchableSetting(
                SettingsSection.FLOATING_BUBBLE,
                L.settings.bubble.overlayPermission,
                keywords = "display over other apps permission overlay"
            ) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f).padding(end = 12.dp)) {
                        Text(
                            L.settings.bubble.overlayPermission,
                            fontSize = 16.sp,
                            fontWeight = androidx.compose.ui.text.font.FontWeight.Medium
                        )
                        Text(
                            if (allowed) L.settings.bubble.overlayAllowed else L.settings.bubble.overlayNotAllowed,
                            fontSize = 13.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    TextButton(onClick = { FloatingBubbleManager.openOverlaySettings(context) }) {
                        Text(L.settings.bubble.allow)
                    }
                }
            }
        }

        SettingsCardRow {
            SearchableSetting(
                SettingsSection.FLOATING_BUBBLE,
                L.settings.bubble.showNow,
                hint = L.settings.bubble.showNowHint,
                keywords = "floating bubble show now minimize test"
            ) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f).padding(end = 12.dp)) {
                        Text(
                            L.settings.bubble.showNow,
                            fontSize = 16.sp,
                            fontWeight = androidx.compose.ui.text.font.FontWeight.Medium
                        )
                        Text(
                            L.settings.bubble.showNowHint,
                            fontSize = 13.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    TextButton(onClick = {
                        if (!Settings.canDrawOverlays(context)) {
                            FloatingBubbleManager.openOverlaySettings(context)
                            Toast.makeText(context, L.settings.bubble.overlayRequired, Toast.LENGTH_SHORT).show()
                        } else if (FloatingBubbleManager.start(context)) {
                            context.findActivity()?.moveTaskToBack(true)
                        }
                    }) {
                        Text(L.settings.bubble.showNow)
                    }
                }
            }
        }
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

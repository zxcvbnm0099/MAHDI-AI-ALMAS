package ai.antigem.ui.bubble

import ai.antigem.data.preferences.AuthPreferences
import ai.antigem.data.service.BackgroundRecovery
import ai.antigem.theme.GeminiTheme
import android.app.AppOpsManager
import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.os.Build
import android.provider.Settings
import android.util.Log
import android.view.Gravity
import android.view.WindowManager
import androidx.compose.ui.platform.ComposeView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

object FloatingBubbleManager : LifecycleOwner, SavedStateRegistryOwner {
    private const val TAG = "FloatingBubble"
    private const val BUBBLE_DP = 58

    private val lifecycleRegistry = LifecycleRegistry(this)
    private val savedStateController = SavedStateRegistryController.create(this)
    override val lifecycle: Lifecycle get() = lifecycleRegistry
    override val savedStateRegistry: SavedStateRegistry get() = savedStateController.savedStateRegistry

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var app: Context? = null
    private var preferences: AuthPreferences? = null
    private var windowManager: WindowManager? = null
    private var bubbleView: ComposeView? = null
    private var bubbleParams: WindowManager.LayoutParams? = null
    private var watchJob: Job? = null

    private val mainForeground = MutableStateFlow(false)
    private val activityOpen = MutableStateFlow(false)
    private val manualShow = MutableStateFlow(false)
    private val refresh = MutableStateFlow(0)

    fun attach(context: Context) {
        val a = context.applicationContext
        app = a
        windowManager = a.getSystemService(WindowManager::class.java)
        if (watchJob != null) return
        preferences = runCatching { AuthPreferences(a) }.getOrNull()
        if (lifecycleRegistry.currentState == Lifecycle.State.INITIALIZED) {
            savedStateController.performRestore(null)
            lifecycleRegistry.currentState = Lifecycle.State.CREATED
        }
        val p = preferences
        if (p == null) {
            Log.w(TAG, "Could not read floating bubble preferences")
            return
        }
        watchJob = scope.launch {
            combine(
                p.isFloatingBubbleEnabled,
                p.autoShowFloatingBubbleOnMinimize,
                mainForeground,
                activityOpen,
                manualShow
            ) { on, automatic, main, floating, manual ->
                on && (automatic || manual) && !main && !floating &&
                    Settings.canDrawOverlays(a) && !BackgroundRecovery.hasExited(a)
            }.combine(refresh) { wanted, _ -> wanted }
                .distinctUntilChanged()
                .collect { wanted ->
                    if (wanted) show() else hide()
                }
        }
        try {
            a.getSystemService(AppOpsManager::class.java)?.startWatchingMode(
                AppOpsManager.OPSTR_SYSTEM_ALERT_WINDOW,
                a.packageName
            ) { _, _ -> refresh.update { it + 1 } }
        } catch (e: RuntimeException) {
            Log.w(TAG, "Could not observe overlay permission", e)
        }
    }

    fun setMainAppForeground(visible: Boolean) {
        mainForeground.value = visible
    }

    fun setActivityOpen(open: Boolean) {
        activityOpen.value = open
    }

    fun start(context: Context): Boolean {
        attach(context)
        manualShow.value = true
        scope.launch { preferences?.saveFloatingBubbleEnabled(true) }
        return Settings.canDrawOverlays(context)
    }

    fun setBubbleEnabled(on: Boolean) {
        if (!on) {
            manualShow.value = false
            hide()
        }
        scope.launch { preferences?.saveFloatingBubbleEnabled(on) }
    }

    fun close() {
        setBubbleEnabled(false)
    }

    fun detach() {
        manualShow.value = false
        hide()
        watchJob?.cancel()
        watchJob = null
    }

    fun openOverlaySettings(context: Context) {
        runCatching {
            context.startActivity(
                Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    android.net.Uri.parse("package:${context.packageName}")
                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }.onFailure {
            runCatching {
                context.startActivity(
                    Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            }
        }
    }

    private fun show() {
        val a = app ?: return
        val wm = windowManager ?: return
        if (bubbleView != null || !Settings.canDrawOverlays(a) || BackgroundRecovery.hasExited(a)) return
        val size = bubbleSizePx(a)
        val overlayType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }
        val p = WindowManager.LayoutParams(
            size,
            size,
            overlayType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            val metrics = a.resources.displayMetrics
            x = (metrics.widthPixels - size - (24 * metrics.density).toInt()).coerceAtLeast(0)
            y = (metrics.heightPixels / 3).coerceAtLeast(0)
            title = "MAHDI AI ALMAS floating bubble"
        }
        val v = ComposeView(a).apply {
            setViewTreeLifecycleOwner(this@FloatingBubbleManager)
            setViewTreeSavedStateRegistryOwner(this@FloatingBubbleManager)
            setContent {
                ai.antigem.i18n.ProvideAppLanguageDirection {
                    GeminiTheme {
                        FloatingBubbleContent(
                            isVisible = true,
                            onClick = { openFloatingChat() },
                            onDrag = { dx, dy -> moveBy(dx, dy) },
                            onSnap = { snapToEdge() },
                            onDismissToDropZone = { close() }
                        )
                    }
                }
            }
        }
        lifecycleRegistry.currentState = Lifecycle.State.RESUMED
        val result = runCatching { wm.addView(v, p) }
        if (result.isFailure) {
            Log.w(TAG, "Could not attach floating bubble", result.exceptionOrNull())
            lifecycleRegistry.currentState = Lifecycle.State.CREATED
            return
        }
        bubbleView = v
        bubbleParams = p
    }

    private fun hide() {
        val v = bubbleView ?: return
        bubbleView = null
        bubbleParams = null
        runCatching { windowManager?.removeView(v) }
        if (lifecycleRegistry.currentState != Lifecycle.State.DESTROYED) {
            lifecycleRegistry.currentState = Lifecycle.State.CREATED
        }
    }

    private fun moveBy(dx: Float, dy: Float) {
        val a = app ?: return
        val v = bubbleView ?: return
        val p = bubbleParams ?: return
        val metrics = a.resources.displayMetrics
        val size = bubbleSizePx(a)
        p.x = (p.x + dx.toInt()).coerceIn(0, maxOf(0, metrics.widthPixels - size))
        p.y = (p.y + dy.toInt()).coerceIn(0, maxOf(0, metrics.heightPixels - size))
        runCatching { windowManager?.updateViewLayout(v, p) }
    }

    private fun snapToEdge() {
        val a = app ?: return
        val v = bubbleView ?: return
        val p = bubbleParams ?: return
        val metrics = a.resources.displayMetrics
        val size = bubbleSizePx(a)
        val margin = (12 * metrics.density).toInt()
        p.x = if (p.x + size / 2 < metrics.widthPixels / 2) {
            margin
        } else {
            (metrics.widthPixels - size - margin).coerceAtLeast(0)
        }
        p.y = p.y.coerceIn(0, maxOf(0, metrics.heightPixels - size))
        runCatching { windowManager?.updateViewLayout(v, p) }
    }

    private fun openFloatingChat() {
        val a = app ?: return
        val intent = Intent(a, FloatingChatActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_SINGLE_TOP or
                Intent.FLAG_ACTIVITY_CLEAR_TOP or
                Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS
        }
        runCatching { a.startActivity(intent) }
            .onFailure { Log.w(TAG, "Could not open floating chat", it) }
        hide()
    }

    private fun bubbleSizePx(context: Context): Int =
        (BUBBLE_DP * context.resources.displayMetrics.density).toInt().coerceAtLeast(1)
}

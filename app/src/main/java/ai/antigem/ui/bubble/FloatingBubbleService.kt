package ai.antigem.ui.bubble

import ai.antigem.data.preferences.AuthPreferences
import ai.antigem.data.service.BackgroundRecovery
import ai.antigem.theme.GeminiTheme
import android.app.AppOpsManager
import android.content.ComponentCallbacks
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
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
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

object FloatingBubbleManager : LifecycleOwner, SavedStateRegistryOwner {
    private const val TAG = "FloatingBubble"
    private const val BUBBLE_DP = 58

    private data class ScreenSize(val width: Int, val height: Int)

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
    private var saveJob: Job? = null
    private var overlayWatchStarted = false
    private var callbacksRegistered = false
    private var bubbleX = 0f
    private var bubbleY = 0f

    private val mainForeground = MutableStateFlow(false)
    private val activityOpen = MutableStateFlow(false)
    private val manualShow = MutableStateFlow(false)
    private val refresh = MutableStateFlow(0)

    private val componentCallbacks = object : ComponentCallbacks {
        override fun onConfigurationChanged(newConfig: Configuration) {
            reposition()
            refresh.update { it + 1 }
        }

        override fun onLowMemory() = Unit
    }

    fun attach(context: Context) {
        val a = context.applicationContext
        app = a
        windowManager = a.getSystemService(WindowManager::class.java)
        registerCallbacks(a)
        registerOverlayWatch(a)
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
                .collect { wanted ->
                    if (wanted) show() else hide()
                }
        }
    }

    fun setMainAppForeground(visible: Boolean) {
        mainForeground.value = visible
        if (visible) manualShow.value = false
    }

    fun setActivityOpen(open: Boolean) {
        activityOpen.value = open
        if (open) manualShow.value = false
    }

    fun start(context: Context): Boolean {
        attach(context)
        if (preferences == null) return false
        manualShow.value = true
        savePreference(true)
        return Settings.canDrawOverlays(context)
    }

    fun setBubbleEnabled(on: Boolean) {
        if (!on) {
            manualShow.value = false
            hide()
        }
        savePreference(on)
    }

    fun close() {
        setBubbleEnabled(false)
    }

    fun detach() {
        manualShow.value = false
        hide()
        watchJob?.cancel()
        watchJob = null
        app?.let { a ->
            if (callbacksRegistered) {
                a.unregisterComponentCallbacks(componentCallbacks)
                callbacksRegistered = false
            }
        }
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

    private fun savePreference(on: Boolean) {
        saveJob?.cancel()
        saveJob = scope.launch { preferences?.saveFloatingBubbleEnabled(on) }
    }

    private fun registerCallbacks(context: Context) {
        if (callbacksRegistered) return
        context.registerComponentCallbacks(componentCallbacks)
        callbacksRegistered = true
    }

    private fun registerOverlayWatch(context: Context) {
        if (overlayWatchStarted) return
        try {
            val ops = context.getSystemService(AppOpsManager::class.java) ?: return
            ops.startWatchingMode(
                AppOpsManager.OPSTR_SYSTEM_ALERT_WINDOW,
                context.packageName
            ) { _, _ -> refresh.update { it + 1 } }
            overlayWatchStarted = true
        } catch (e: RuntimeException) {
            Log.w(TAG, "Could not observe overlay permission", e)
        }
    }

    private fun show() {
        val a = app ?: return
        val wm = windowManager ?: return
        if (bubbleView != null || !Settings.canDrawOverlays(a) || BackgroundRecovery.hasExited(a)) return
        val screen = screenSize(a)
        val size = bubbleSizePx(a)
        val density = a.resources.displayMetrics.density
        bubbleX = (screen.width - size - (24 * density)).coerceAtLeast(0f)
        bubbleY = (screen.height / 3f).coerceAtLeast(0f)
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
            x = bubbleX.roundToInt()
            y = bubbleY.roundToInt()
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
        val v = bubbleView
        bubbleView = null
        bubbleParams = null
        if (v != null) runCatching { windowManager?.removeView(v) }
        if (lifecycleRegistry.currentState.isAtLeast(Lifecycle.State.CREATED) &&
            lifecycleRegistry.currentState != Lifecycle.State.DESTROYED
        ) {
            lifecycleRegistry.currentState = Lifecycle.State.CREATED
        }
    }

    private fun moveBy(dx: Float, dy: Float) {
        val a = app ?: return
        val v = bubbleView ?: return
        val p = bubbleParams ?: return
        val screen = screenSize(a)
        val size = bubbleSizePx(a)
        bubbleX = (bubbleX + dx).coerceIn(0f, maxX(screen, size))
        bubbleY = (bubbleY + dy).coerceIn(0f, maxY(screen, size))
        p.x = bubbleX.roundToInt()
        p.y = bubbleY.roundToInt()
        runCatching { windowManager?.updateViewLayout(v, p) }
    }

    private fun snapToEdge() {
        val a = app ?: return
        val v = bubbleView ?: return
        val p = bubbleParams ?: return
        val screen = screenSize(a)
        val size = bubbleSizePx(a)
        val margin = (12 * a.resources.displayMetrics.density).toInt()
        bubbleX = if (bubbleX + size / 2f < screen.width / 2f) {
            margin.toFloat()
        } else {
            (screen.width - size - margin).toFloat().coerceAtLeast(0f)
        }
        bubbleY = bubbleY.coerceIn(0f, maxY(screen, size))
        p.x = bubbleX.roundToInt()
        p.y = bubbleY.roundToInt()
        runCatching { windowManager?.updateViewLayout(v, p) }
    }

    private fun reposition() {
        val a = app ?: return
        val v = bubbleView ?: return
        val p = bubbleParams ?: return
        val screen = screenSize(a)
        val size = bubbleSizePx(a)
        bubbleX = bubbleX.coerceIn(0f, maxX(screen, size))
        bubbleY = bubbleY.coerceIn(0f, maxY(screen, size))
        p.width = size
        p.height = size
        p.x = bubbleX.roundToInt()
        p.y = bubbleY.roundToInt()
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
        val result = runCatching { a.startActivity(intent) }
        if (result.isFailure) {
            Log.w(TAG, "Could not open floating chat", result.exceptionOrNull())
            return
        }
        activityOpen.value = true
        manualShow.value = false
        hide()
    }

    private fun screenSize(context: Context): ScreenSize {
        val wm = windowManager
        if (Build.VERSION.SDK_INT >= 30 && wm != null) {
            val bounds = runCatching { wm.maximumWindowMetrics.bounds }.getOrNull()
            if (bounds != null) return ScreenSize(bounds.width(), bounds.height())
        }
        val metrics = context.resources.displayMetrics
        return ScreenSize(metrics.widthPixels, metrics.heightPixels)
    }

    private fun bubbleSizePx(context: Context): Int =
        (BUBBLE_DP * context.resources.displayMetrics.density).toInt().coerceAtLeast(1)

    private fun maxX(screen: ScreenSize, size: Int): Float =
        (screen.width - size).coerceAtLeast(0).toFloat()

    private fun maxY(screen: ScreenSize, size: Int): Float =
        (screen.height - size).coerceAtLeast(0).toFloat()
}

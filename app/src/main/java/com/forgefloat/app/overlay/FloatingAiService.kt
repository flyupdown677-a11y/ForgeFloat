package com.forgefloat.app.overlay

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.graphics.PixelFormat
import android.os.Build
import android.os.IBinder
import android.view.Gravity
import android.view.WindowManager
import android.view.inputmethod.InputMethodManager
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.ComposeView
import androidx.core.app.NotificationCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.forgefloat.app.BuildConfig
import com.forgefloat.core.agent.ForgeAgentOrchestrator
import com.forgefloat.core.data.ActiveSession
import com.forgefloat.core.data.ActiveSessionStore
import com.forgefloat.core.data.db.McpDao
import com.forgefloat.core.data.db.TurnDao
import com.forgefloat.core.ui.ForgeFloatTheme
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

enum class OverlayMode { BUBBLE, MINI_PILL, EXPANDED, LANDSCAPE_DOCK }

@AndroidEntryPoint
class FloatingAiService : Service() {

    @Inject lateinit var orchestrator: ForgeAgentOrchestrator
    @Inject lateinit var sessionStore: ActiveSessionStore
    @Inject lateinit var turnDao: TurnDao
    @Inject lateinit var mcpDao: McpDao

    private lateinit var wm: WindowManager
    private lateinit var composeView: ComposeView
    private lateinit var params: WindowManager.LayoutParams
    private val lifecycleOwner = OverlayLifecycleOwner()
    private var currentMode: OverlayMode = OverlayMode.BUBBLE

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP_OVERLAY) {
            orchestrator.stopCurrentRun()
            stopSelf()
            return START_NOT_STICKY
        }
        return START_STICKY
    }

    override fun onCreate() {
        super.onCreate()
        startForegroundCompat()
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 24
            y = 240
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
        }

        lifecycleOwner.onCreate()
        composeView = ComposeView(this).apply {
            setViewTreeLifecycleOwner(lifecycleOwner)
            setViewTreeViewModelStoreOwner(lifecycleOwner)
            setViewTreeSavedStateRegistryOwner(lifecycleOwner)
            setContent {
                val session by sessionStore.sessionFlow.collectAsStateWithLifecycle(ActiveSession())
                ForgeFloatTheme {
                    FloatingOverlayRoot(
                        orchestrator = orchestrator,
                        turnDao = turnDao,
                        mcpDao = mcpDao,
                        projectId = session.projectId,
                        chatId = session.chatId,
                        appVersion = BuildConfig.VERSION_NAME,
                        onModeChange = ::applyOverlayMode,
                        onDragBy = { dx, dy ->
                            params.x += dx.toInt()
                            params.y += dy.toInt()
                            wm.updateViewLayout(this, params)
                        },
                        onCloseService = { stopSelf() }
                    )
                }
            }
        }
        wm.addView(composeView, params)
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (::composeView.isInitialized && currentMode in setOf(OverlayMode.EXPANDED, OverlayMode.LANDSCAPE_DOCK)) {
            applyOverlayMode(currentMode)
        }
    }

    private fun applyOverlayMode(mode: OverlayMode) {
        currentMode = mode
        val dm = resources.displayMetrics
        when (mode) {
            OverlayMode.BUBBLE, OverlayMode.MINI_PILL -> {
                val imm = getSystemService(InputMethodManager::class.java)
                imm?.hideSoftInputFromWindow(composeView.windowToken, 0)
                params.flags = params.flags or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                params.gravity = Gravity.TOP or Gravity.START
                params.width = WindowManager.LayoutParams.WRAP_CONTENT
                params.height = WindowManager.LayoutParams.WRAP_CONTENT
            }
            OverlayMode.EXPANDED -> {
                params.flags = params.flags and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE.inv()
                params.gravity = Gravity.CENTER
                params.x = 0
                params.y = 0
                params.width = (dm.widthPixels * 0.94f).toInt()
                params.height = (dm.heightPixels * 0.68f).toInt()
            }
            OverlayMode.LANDSCAPE_DOCK -> {
                params.flags = params.flags and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE.inv()
                params.gravity = Gravity.TOP or Gravity.END
                params.x = 0
                params.y = 0
                params.width = (dm.widthPixels * 0.44f).toInt()
                params.height = (dm.heightPixels * 0.94f).toInt()
            }
        }
        wm.updateViewLayout(composeView, params)
    }

    private fun startForegroundCompat() {
        val channelId = "forgefloat_overlay"
        val mgr = getSystemService(NotificationManager::class.java)
        mgr.createNotificationChannel(
            NotificationChannel(channelId, "ForgeFloat Overlay", NotificationManager.IMPORTANCE_LOW)
        )
        val stopIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, FloatingAiService::class.java).setAction(ACTION_STOP_OVERLAY),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val notification: Notification = NotificationCompat.Builder(this, channelId)
            .setSmallIcon(com.forgefloat.app.R.drawable.ic_stat_forgefloat)
            .setContentTitle("ForgeFloat active")
            .setContentText("Floating AI ready for Rustudio")
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Stop", stopIntent)
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(101, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(101, notification)
        }
    }

    override fun onDestroy() {
        runCatching { wm.removeView(composeView) }
        lifecycleOwner.onDestroy()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val ACTION_STOP_OVERLAY = "com.forgefloat.app.STOP_OVERLAY"
    }
}

package com.assistentedecorridas.app.overlay

import android.annotation.SuppressLint
import android.app.Service
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.assistentedecorridas.app.MainActivity
import com.assistentedecorridas.app.camera.DashcamService
import com.assistentedecorridas.app.service.MonitorCoordinator
import com.assistentedecorridas.app.service.RideMonitorService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlin.math.abs

/**
 * Ícone flutuante ultraleve (WindowManager puro sem árvore Compose secundária)
 * para acesso rápido ao Assistente de Corridas, pausa e gravação de segurança de 2 min.
 */
class FloatingQuickAccessService : Service() {

    companion object {
        const val ACTION_SHOW = "com.assistentedecorridas.app.overlay.SHOW"
        const val ACTION_HIDE = "com.assistentedecorridas.app.overlay.HIDE"
    }

    private lateinit var windowManager: WindowManager
    private var rootContainer: LinearLayout? = null
    private var badgeButton: TextView? = null
    private var quickMenuLayout: LinearLayout? = null
    private var recordBtn: TextView? = null
    private var pauseBtn: TextView? = null
    private var layoutParams: WindowManager.LayoutParams? = null

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var isMenuExpanded = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_HIDE -> {
                removeOverlay()
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_SHOW, null -> {
                if (!Settings.canDrawOverlays(this)) {
                    MonitorCoordinator.onFloatingIconChanged(false)
                    stopSelf()
                    return START_NOT_STICKY
                }
                if (rootContainer == null) {
                    createOverlayView()
                    observeCoordinatorState()
                }
            }
        }
        return START_NOT_STICKY
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun createOverlayView() {
        val density = resources.displayMetrics.density
        val sizePx = (48 * density).toInt()

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val iconView = TextView(this).apply {
            text = "AC"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            gravity = Gravity.CENTER
            width = sizePx
            height = sizePx
            background = buildCircleBackground(Color.parseColor("#0F172A"), Color.parseColor("#334155"))
        }

        val menu = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            setPadding((10 * density).toInt(), (8 * density).toInt(), (10 * density).toInt(), (8 * density).toInt())
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 12 * density
                setColor(Color.parseColor("#EE0F172A"))
                setStroke((1 * density).toInt(), Color.parseColor("#475569"))
            }
        }

        val openAppBtn = createMenuButton("Abrir Assistente") {
            collapseMenu()
            val launch = Intent(this, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            }
            startActivity(launch)
        }

        val dashcamToggleBtn = createMenuButton("Gravar 2 min") {
            val state = MonitorCoordinator.uiState.value
            val intent = Intent(this, DashcamService::class.java).apply {
                if (state.isDashcamRecording) {
                    action = DashcamService.ACTION_STOP
                } else {
                    action = DashcamService.ACTION_START
                    putExtra(DashcamService.EXTRA_USE_FRONT, state.dashcamUseFrontCamera)
                    putExtra(DashcamService.EXTRA_LOW_POWER_480P, state.dashcamLowPower480p)
                }
            }
            ContextCompat.startForegroundService(this, intent)
            collapseMenu()
        }
        recordBtn = dashcamToggleBtn

        val monitorToggleBtn = createMenuButton("Pausar leitura") {
            val state = MonitorCoordinator.uiState.value
            if (state.isMonitoringActive) {
                val intent = Intent(this, RideMonitorService::class.java).apply {
                    action = if (state.isPaused) RideMonitorService.ACTION_RESUME else RideMonitorService.ACTION_PAUSE
                }
                startService(intent)
            }
            collapseMenu()
        }
        pauseBtn = monitorToggleBtn

        val hideBtn = createMenuButton("Ocultar ícone") {
            removeOverlay()
            stopSelf()
        }

        menu.addView(openAppBtn)
        menu.addView(dashcamToggleBtn)
        menu.addView(monitorToggleBtn)
        menu.addView(hideBtn)

        val menuLp = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply {
            marginStart = (8 * density).toInt()
        }

        container.addView(iconView)
        container.addView(menu, menuLp)

        val overlayType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            overlayType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = (16 * density).toInt()
            y = (220 * density).toInt()
        }

        var initialX = 0
        var initialY = 0
        var touchStartX = 0f
        var touchStartY = 0f
        var moved = false

        iconView.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = params.x
                    initialY = params.y
                    touchStartX = event.rawX
                    touchStartY = event.rawY
                    moved = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - touchStartX).toInt()
                    val dy = (event.rawY - touchStartY).toInt()
                    if (abs(dx) > 8 || abs(dy) > 8) moved = true
                    params.x = initialX + dx
                    params.y = initialY + dy
                    runCatching { windowManager.updateViewLayout(container, params) }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!moved) {
                        toggleMenu()
                    }
                    true
                }
                else -> false
            }
        }

        windowManager.addView(container, params)
        rootContainer = container
        badgeButton = iconView
        quickMenuLayout = menu
        layoutParams = params
        MonitorCoordinator.onFloatingIconChanged(true)
    }

    private fun createMenuButton(label: String, onClick: () -> Unit): TextView {
        val density = resources.displayMetrics.density
        return TextView(this).apply {
            text = label
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setPadding((10 * density).toInt(), (8 * density).toInt(), (10 * density).toInt(), (8 * density).toInt())
            setOnClickListener { onClick() }
        }
    }

    private fun toggleMenu() {
        isMenuExpanded = !isMenuExpanded
        quickMenuLayout?.visibility = if (isMenuExpanded) View.VISIBLE else View.GONE
    }

    private fun collapseMenu() {
        isMenuExpanded = false
        quickMenuLayout?.visibility = View.GONE
    }

    private fun observeCoordinatorState() {
        serviceScope.launch {
            MonitorCoordinator.uiState.collectLatest { state ->
                val bgColor = when {
                    state.isDashcamRecording -> Color.parseColor("#B91C1C")
                    state.isMonitoringActive && !state.isPaused -> Color.parseColor("#15803D")
                    else -> Color.parseColor("#0F172A")
                }
                val strokeColor = if (state.isDashcamRecording) Color.parseColor("#FCA5A5") else Color.parseColor("#94A3B8")
                badgeButton?.background = buildCircleBackground(bgColor, strokeColor)
                badgeButton?.text = if (state.isDashcamRecording) "REC" else "AC"

                recordBtn?.text = if (state.isDashcamRecording) "Parar gravação" else "Gravar vídeo (2 min)"
                pauseBtn?.text = when {
                    !state.isMonitoringActive -> "Monitoramento parado"
                    state.isPaused -> "Retomar leitura"
                    else -> "Pausar leitura"
                }
            }
        }
    }

    private fun buildCircleBackground(fillColor: Int, strokeColor: Int): GradientDrawable {
        val density = resources.displayMetrics.density
        return GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(fillColor)
            setStroke((2 * density).toInt(), strokeColor)
        }
    }

    private fun removeOverlay() {
        rootContainer?.let { view ->
            runCatching { windowManager.removeView(view) }
        }
        rootContainer = null
        badgeButton = null
        quickMenuLayout = null
        MonitorCoordinator.onFloatingIconChanged(false)
    }

    override fun onDestroy() {
        super.onDestroy()
        serviceScope.cancel()
        removeOverlay()
    }
}

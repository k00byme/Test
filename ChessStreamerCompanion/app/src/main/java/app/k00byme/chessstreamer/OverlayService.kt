package app.k00byme.chessstreamer

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.Xml
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import org.json.JSONArray
import org.xmlpull.v1.XmlPullParser
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

class OverlayService : Service() {
    companion object {
        const val ACTION_START = "app.k00byme.chessstreamer.START_OVERLAY"
        const val ACTION_STOP = "app.k00byme.chessstreamer.STOP_OVERLAY"
        const val ACTION_UPDATE = "app.k00byme.chessstreamer.CHESS_UPDATE"
        const val ACTION_EXTERNAL_MODE = "app.k00byme.chessassistant.EXTERNAL_MODE"
        const val ACTION_AUTO = "app.k00byme.chessassistant.AUTO"
        const val ACTION_RECORDING_STATE = "app.k00byme.chessstreamer.RECORDING_STATE"
        private const val CHANNEL_ID = "chess_overlay"
        private const val NOTIFICATION_ID = 7101
    }

    private lateinit var windowManager: WindowManager
    private lateinit var boardView: BoardOverlayView
    private lateinit var panelWindow: LinearLayout
    private lateinit var panelParams: WindowManager.LayoutParams
    private lateinit var panelStatus: TextView
    private lateinit var evaluationBadge: TextView
    private lateinit var minimizedChip: Button
    private lateinit var autoButton: Button
    private lateinit var recordButton: Button
    private lateinit var boardParams: WindowManager.LayoutParams
    private var autoEnabled = false
    private var recordingActive = false
    private var receiverRegistered = false
    private var boardAdded = false
    private var panelAdded = false
    private val handler = Handler(Looper.getMainLooper())
    private val heartbeat = object : Runnable {
        override fun run() {
            sendExternalMode(true)
            handler.postDelayed(this, 2_000L)
        }
    }

    private val dataReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                ACTION_RECORDING_STATE -> {
                    recordingActive = intent.getBooleanExtra("recording", false)
                    updateRecordButton()
                    setKeepScreenOn(recordingActive)
                    val message = intent.getStringExtra("message").orEmpty()
                    if (!recordingActive && message.isNotBlank()) {
                        panelStatus.text = message
                    }
                    return
                }
                ACTION_UPDATE -> Unit
                else -> return
            }
            val state = runCatching {
                val array = JSONArray(intent.getStringExtra("candidates") ?: "[]")
                val moves = ArrayList<MoveCandidate>()
                for (i in 0 until array.length()) {
                    val obj = array.optJSONObject(i) ?: continue
                    val uci = obj.optString("move", "")
                    if (Regex("^[a-h][1-8][a-h][1-8][qrbn]?$").matches(uci)) {
                        moves += MoveCandidate(uci, obj.optString("label", ""), "")
                        break
                    }
                }
                BoardOverlayState(
                    fen = intent.getStringExtra("fen") ?: "",
                    x = intent.getFloatExtra("board_x", 0f),
                    y = intent.getFloatExtra("board_y", 0f),
                    size = intent.getFloatExtra("board_size", 0f),
                    flipped = intent.getBooleanExtra("flipped", false),
                    evaluation = intent.getDoubleExtra("evaluation", 0.0),
                    mate = intent.getIntExtra("mate", 0),
                    candidates = moves,
                    specialMove = intent.getStringExtra("special_move") ?: "",
                    feedback = intent.getStringExtra("feedback") ?: "",
                    feedbackFrom = intent.getStringExtra("feedback_from") ?: "",
                    feedbackTo = intent.getStringExtra("feedback_to") ?: ""
                )
            }.getOrNull() ?: return
            val evalText = when {
                state.mate > 0 -> "Mate em ${state.mate}"
                state.mate < 0 -> "Mate contra em ${kotlin.math.abs(state.mate)}"
                else -> String.format(java.util.Locale.US, "%+.2f", state.evaluation)
            }
            val bestMove = state.candidates.firstOrNull()?.move
            val moveText = if (bestMove != null) "${bestMove.substring(0, 2)} → ${bestMove.substring(2, 4)}" else "Aguardando melhor lance"
            panelStatus.text = "MELHOR LANCE\n$moveText"
            evaluationBadge.text = evalText
            autoEnabled = intent.getBooleanExtra("auto_enabled", autoEnabled)
            autoButton.visibility = if (intent.getBooleanExtra("is_bot", false)) View.VISIBLE else View.GONE
            autoButton.text = if (autoEnabled) "AUTO • LIGADA" else "AUTO • DESLIGADA"
            boardView.setState(state)
        }
    }

    override fun onCreate() {
        super.onCreate()
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        createNotificationChannel()
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(NOTIFICATION_ID, buildNotification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIFICATION_ID, buildNotification())
        }
        createWindows()
        val filter = IntentFilter().apply {
            addAction(ACTION_UPDATE)
            addAction(ACTION_RECORDING_STATE)
        }
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(dataReceiver, filter, Context.RECEIVER_EXPORTED)
        } else {
            @Suppress("DEPRECATION")
            registerReceiver(dataReceiver, filter)
        }
        receiverRegistered = true
        sendExternalMode(true)
        handler.postDelayed(heartbeat, 2_000L)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) stopSelf()
        return START_STICKY
    }

    private fun createWindows() {
        boardView = BoardOverlayView(this)
        boardParams = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            android.graphics.PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            if (Build.VERSION.SDK_INT >= 28) {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
        windowManager.addView(boardView, boardParams)
        boardAdded = true

        panelStatus = TextView(this).apply {
            text = "Conectando ao Chess.com…"
            textSize = 12.5f
            setTextColor(0xFFF1F5F9.toInt())
            typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
            setPadding(dp(14), dp(9), dp(14), dp(8))
        }
        evaluationBadge = TextView(this).apply {
            text = "—"
            textSize = 20f
            setTextColor(0xFFB7E08A.toInt())
            typeface = android.graphics.Typeface.create("sans-serif-bold", android.graphics.Typeface.NORMAL)
            setPadding(dp(14), dp(4), dp(14), dp(2))
        }
        val header = TextView(this).apply {
            text = "♟  CHESS STREAMER     ⋮⋮"
            textSize = 13f
            setTextColor(0xFFB6D9FF.toInt())
            typeface = android.graphics.Typeface.create("sans-serif-bold", android.graphics.Typeface.NORMAL)
            setPadding(dp(14), dp(12), dp(14), dp(11))
            background = roundedBackground(0xF0223042.toInt(), 0x665E7B99, 17)
        }
        val minimize = Button(this).apply {
            text = "Minimizar"
            isAllCaps = false
            setOnClickListener { setPanelExpanded(false) }
        }.also { styleButton(it, 0xD92A3544.toInt()) }
        val close = Button(this).apply {
            text = "Fechar"
            isAllCaps = false
            setOnClickListener { stopSelf() }
        }.also { styleButton(it, 0xD9433038.toInt()) }
        autoButton = Button(this).apply {
            text = "AUTO • DESLIGADA"
            isAllCaps = false
            visibility = View.GONE
            setOnClickListener {
                autoEnabled = !autoEnabled
                text = if (autoEnabled) "AUTO • LIGADA" else "AUTO • DESLIGADA"
                sendBroadcast(Intent(ACTION_AUTO).setPackage("com.chess").putExtra("enabled", autoEnabled))
            }
        }.also { styleButton(it, 0xD92F4938.toInt()) }
        recordButton = Button(this).apply {
            text = "Iniciar gravação"
            isAllCaps = false
            setOnClickListener { toggleRecording() }
        }.also { styleButton(it, 0xD92C6247.toInt()) }

        val primaryActions = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(8), dp(2), dp(8), dp(3))
            addView(recordButton, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(42)
            ))
            addView(autoButton, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(38)
            ).apply { topMargin = dp(5) })
        }
        val secondaryActions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(8), dp(2), dp(8), dp(9))
            addView(minimize, LinearLayout.LayoutParams(0, dp(38), 1f).apply {
                marginEnd = dp(5)
            })
            addView(close, LinearLayout.LayoutParams(0, dp(38), 1f).apply {
                marginStart = dp(5)
            })
        }
        val expanded = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.TRANSPARENT)
            addView(header, LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            addView(evaluationBadge, LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            addView(panelStatus, LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            addView(primaryActions, LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            addView(secondaryActions, LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            elevation = dp(14).toFloat()
        }
        minimizedChip = Button(this).apply {
            text = "♟"
            isAllCaps = false
            textSize = 18f
            setTextColor(Color.WHITE)
            background = roundedBackground(0xE9223042.toInt(), 0x887EB6D9.toInt(), 28)
            setOnClickListener { setPanelExpanded(true) }
            visibility = View.GONE
        }
        panelWindow = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = roundedBackground(0xE91A2331.toInt(), 0x887C92AD.toInt(), 18)
            clipToOutline = true
            elevation = dp(14).toFloat()
            addView(expanded)
            addView(minimizedChip, LinearLayout.LayoutParams(dp(54), dp(48)))
        }
        panelParams = WindowManager.LayoutParams(
            dp(278), WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            android.graphics.PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = dp(12)
            y = dp(54)
        }
        windowManager.addView(panelWindow, panelParams)
        panelAdded = true
        header.setOnTouchListener { _, event -> dragPanel(event) }
        setPanelExpanded(true)
    }

    private var dragStartX = 0f
    private var dragStartY = 0f
    private var startWindowX = 0
    private var startWindowY = 0

    private fun dragPanel(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                dragStartX = event.rawX
                dragStartY = event.rawY
                startWindowX = panelParams.x
                startWindowY = panelParams.y
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                panelParams.x = startWindowX + (event.rawX - dragStartX).toInt()
                panelParams.y = startWindowY + (event.rawY - dragStartY).toInt()
                val metrics = resources.displayMetrics
                panelParams.x = panelParams.x.coerceIn(0, max(0, metrics.widthPixels - dp(80)))
                panelParams.y = panelParams.y.coerceIn(0, max(0, metrics.heightPixels - dp(60)))
                runCatching { windowManager.updateViewLayout(panelWindow, panelParams) }
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> return true
        }
        return false
    }

    private fun toggleRecording() {
        if (recordingActive) {
            startService(Intent(this, ScreenRecordService::class.java).setAction(ScreenRecordService.ACTION_STOP))
        } else {
            val intent = Intent(this, CaptureConsentActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
            startActivity(intent)
        }
    }

    private fun updateRecordButton() {
        if (!::recordButton.isInitialized) return
        recordButton.text = if (recordingActive) "Parar gravação" else "Iniciar gravação"
        recordButton.background = roundedBackground(
            if (recordingActive) 0xE9A33B45.toInt() else 0xD92C6247.toInt(),
            if (recordingActive) 0x99FFB1B8.toInt() else 0x998AD9A8.toInt(),
            12
        )
    }

    private fun setKeepScreenOn(enabled: Boolean) {
        if (!::boardParams.isInitialized || !boardAdded) return
        val oldFlags = boardParams.flags
        boardParams.flags = if (enabled) {
            oldFlags or WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
        } else {
            oldFlags and WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON.inv()
        }
        if (oldFlags != boardParams.flags) {
            runCatching { windowManager.updateViewLayout(boardView, boardParams) }
        }
    }

    private fun roundedBackground(color: Int, stroke: Int, radiusDp: Int) =
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            setColor(color)
            cornerRadius = dp(radiusDp).toFloat()
            setStroke(dp(1), stroke)
        }

    private fun styleButton(button: Button, color: Int) {
        button.setTextColor(0xFFF8FAFC.toInt())
        button.textSize = 11.5f
        button.typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
        button.isAllCaps = false
        button.minimumHeight = dp(38)
        button.setPadding(dp(5), 0, dp(5), 0)
        button.background = roundedBackground(color, 0x556B7C91, 12)
        button.stateListAnimator = null
    }

    private fun setPanelExpanded(expanded: Boolean) {
        if (!::panelWindow.isInitialized) return
        panelWindow.getChildAt(0).visibility = if (expanded) View.VISIBLE else View.GONE
        minimizedChip.visibility = if (expanded) View.GONE else View.VISIBLE
        panelWindow.requestLayout()
        runCatching { windowManager.updateViewLayout(panelWindow, panelParams) }
    }

    private fun sendExternalMode(enabled: Boolean) {
        sendBroadcast(
            Intent(ACTION_EXTERNAL_MODE)
                .setPackage("com.chess")
                .putExtra("enabled", enabled)
        )
    }

    private fun buildNotification(): Notification {
        val stop = Intent(this, OverlayService::class.java).setAction(ACTION_STOP)
        val stopPending = PendingIntent.getService(
            this, 7102, stop, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val openPending = PendingIntent.getActivity(
            this, 7103, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val builder = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, CHANNEL_ID) else Notification.Builder(this)
        return builder.setSmallIcon(android.R.drawable.ic_menu_view)
            .setContentTitle("Chess Streamer ativo")
            .setContentText("Painel separado do Chess.com")
            .setContentIntent(openPending)
            .setOngoing(true)
            .addAction(Notification.Action.Builder(null, "Fechar painel", stopPending).build())
            .build()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "Painel Chess Streamer", NotificationManager.IMPORTANCE_LOW)
            )
        }
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        sendExternalMode(false)
        if (receiverRegistered) runCatching { unregisterReceiver(dataReceiver) }
        if (panelAdded) runCatching { windowManager.removeView(panelWindow) }
        if (boardAdded) runCatching { windowManager.removeView(boardView) }
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private data class MoveCandidate(val move: String, val label: String, val predictedReply: String)
    private data class BoardOverlayState(
        val fen: String, val x: Float, val y: Float, val size: Float,
        val flipped: Boolean, val evaluation: Double, val mate: Int,
        val candidates: List<MoveCandidate>, val specialMove: String,
        val feedback: String, val feedbackFrom: String, val feedbackTo: String
    )

    private class BoardOverlayView(context: Context) : View(context) {
        private val arrowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        private val meterPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xCC111318.toInt() }
        private val coachCache = HashMap<String, Drawable?>()
        private var state: BoardOverlayState? = null

        fun setState(value: BoardOverlayState) {
            state = value
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val s = state ?: return
            if (s.size <= 0f) return
            val left = s.x
            val top = s.y
            val size = s.size
            val square = size / 8f
            val meterWidth = max(dp(4f), square * 0.055f)
            val meterLeft = left - dp(7f) - meterWidth
            canvas.drawRoundRect(RectF(meterLeft, top, meterLeft + meterWidth, top + size), dp(3f), dp(3f), meterPaint)
            val fraction = when {
                s.mate > 0 -> 1f
                s.mate < 0 -> 0f
                else -> (0.5 + 0.5 * kotlin.math.tanh(s.evaluation / 3.5)).toFloat().coerceIn(0.02f, 0.98f)
            }
            meterPaint.color = 0xFFF4F1E8.toInt()
            canvas.drawRoundRect(
                RectF(meterLeft, top + size * (1f - fraction), meterLeft + meterWidth, top + size),
                dp(3f), dp(3f), meterPaint
            )
            meterPaint.color = 0xCC111318.toInt()

            s.candidates.firstOrNull()?.let { best ->
                drawCoachTint(canvas, left, top, square, s.flipped, best.move, 0xFF81B64C.toInt())
                drawCoachBadge(canvas, left, top, square, s.flipped, "best", best.move.substring(2, 4))
                if (isUci(best.predictedReply)) {
                    drawCoachTint(canvas, left, top, square, s.flipped, best.predictedReply, 0xFF81B64C.toInt())
                    drawCoachBadge(canvas, left, top, square, s.flipped, "best", best.predictedReply.substring(2, 4))
                }
            }
            s.candidates.take(2).forEachIndexed { index, candidate ->
                drawMove(canvas, s, candidate.move, if (index == 0) 0xFF2F73D8.toInt() else 0xFFFFA12B.toInt())
            }
            if (s.candidates.size >= 3) drawMove(canvas, s, s.candidates[2].move, 0xFFBD75FF.toInt())
            else if (isUci(s.specialMove)) drawMove(canvas, s, s.specialMove, 0xFFBD75FF.toInt())

            if (s.feedback.isNotBlank() && s.feedbackTo.matches(Regex("[a-h][1-8]"))) {
                val color = coachColor(s.feedback)
                if (s.feedbackFrom.matches(Regex("[a-h][1-8]"))) {
                    drawCoachTint(canvas, left, top, square, s.flipped, s.feedbackFrom + s.feedbackTo, color)
                }
                drawCoachBadge(canvas, left, top, square, s.flipped, s.feedback, s.feedbackTo)
            }
        }

        private fun drawMove(canvas: Canvas, s: BoardOverlayState, move: String, color: Int) {
            if (!isUci(move)) return
            val from = squareCenter(move.substring(0, 2), s.flipped)
            val to = squareCenter(move.substring(2, 4), s.flipped)
            val x1 = s.x + (from.first + 0.5f) * (s.size / 8f)
            val y1 = s.y + (from.second + 0.5f) * (s.size / 8f)
            val x2 = s.x + (to.first + 0.5f) * (s.size / 8f)
            val y2 = s.y + (to.second + 0.5f) * (s.size / 8f)
            val dx = x2 - x1
            val dy = y2 - y1
            val length = hypot(dx, dy)
            if (length < 1f) return
            val ux = dx / length
            val uy = dy / length
            val nx = -uy
            val ny = ux
            val width = s.size / 8f * 0.22f
            val headWidth = s.size / 8f * 0.62f
            val headLength = min(s.size / 8f * 0.68f, length * 0.36f)
            val baseX = x2 - ux * headLength
            val baseY = y2 - uy * headLength
            val path = Path().apply {
                moveTo(x1 + nx * width / 2f, y1 + ny * width / 2f)
                lineTo(baseX + nx * width / 2f, baseY + ny * width / 2f)
                lineTo(baseX + nx * headWidth / 2f, baseY + ny * headWidth / 2f)
                lineTo(x2, y2)
                lineTo(baseX - nx * headWidth / 2f, baseY - ny * headWidth / 2f)
                lineTo(baseX - nx * width / 2f, baseY - ny * width / 2f)
                lineTo(x1 - nx * width / 2f, y1 - ny * width / 2f)
                close()
            }
            arrowPaint.color = color
            arrowPaint.alpha = 190
            canvas.drawPath(path, arrowPaint)
            arrowPaint.alpha = 255
        }

        private fun coachColor(classification: String): Int = when (classification.lowercase()) {
            "brilliant" -> 0xFF1BACA6.toInt()
            "great", "great_find" -> 0xFF749BBF.toInt()
            "inaccuracy" -> 0xFFF7C631.toInt()
            "mistake" -> 0xFFFFA459.toInt()
            "miss" -> 0xFFFF7769.toInt()
            "blunder" -> 0xFFFA412D.toInt()
            else -> 0xFF81B64C.toInt()
        }

        private fun drawCoachTint(
            canvas: Canvas, left: Float, top: Float, square: Float,
            flipped: Boolean, move: String, color: Int
        ) {
            if (!isUci(move)) return
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.FILL
                this.color = color
                alpha = 105
            }
            val from = squareCenter(move.substring(0, 2), flipped)
            val to = squareCenter(move.substring(2, 4), flipped)
            canvas.drawRect(left + from.first * square, top + from.second * square,
                left + (from.first + 1) * square, top + (from.second + 1) * square, paint)
            canvas.drawRect(left + to.first * square, top + to.second * square,
                left + (to.first + 1) * square, top + (to.second + 1) * square, paint)
        }

        private fun drawCoachBadge(
            canvas: Canvas, left: Float, top: Float, square: Float,
            flipped: Boolean, classification: String, destination: String
        ) {
            val drawable = coachDrawable(classification) ?: return
            val (column, row) = squareCenter(destination, flipped)
            val cellLeft = left + column * square
            val cellTop = top + row * square
            val badgeSize = square * 0.36f
            val x = cellLeft + square * if (column == 7) 0.60f else 0.78f
            val y = cellTop - square * 0.13f
            val rect = RectF(x, y, x + badgeSize, y + badgeSize)
            val color = when (classification.lowercase()) {
                "brilliant" -> 0xFF1BACA6.toInt()
                "great", "great_find" -> 0xFF749BBF.toInt()
                "inaccuracy" -> 0xFFF7C631.toInt()
                "mistake" -> 0xFFFFA459.toInt()
                "miss" -> 0xFFFF7769.toInt()
                "blunder" -> 0xFFFA412D.toInt()
                else -> 0xFF81B64C.toInt()
            }
            meterPaint.color = color
            canvas.drawCircle(rect.centerX(), rect.centerY(), badgeSize / 2f, meterPaint)
            drawable.setBounds(rect.left.toInt(), rect.top.toInt(), rect.right.toInt(), rect.bottom.toInt())
            drawable.draw(canvas)
        }

        private fun coachDrawable(raw: String): Drawable? {
            val key = if (raw.equals("great_find", true)) "great" else raw.lowercase()
            val known = setOf("best", "excellent", "good", "great", "brilliant", "book", "inaccuracy", "mistake", "miss", "blunder", "forced")
            if (key !in known) return null
            if (coachCache.containsKey(key)) {
                return coachCache[key]?.constantState?.newDrawable(resources)?.mutate()
            }
            val loaded = runCatching {
                context.assets.open("coach-icons/$key.xml").use { input ->
                    val parser = Xml.newPullParser()
                    parser.setInput(input, "UTF-8")
                    var event = parser.eventType
                    while (event != XmlPullParser.START_TAG && event != XmlPullParser.END_DOCUMENT) event = parser.next()
                    Drawable.createFromXml(resources, parser)
                }
            }.getOrNull()
            coachCache[key] = loaded
            return loaded
        }

        private fun squareCenter(squareName: String, flipped: Boolean): Pair<Int, Int> {
            val file = squareName[0] - 'a'
            val rank = squareName[1] - '1'
            return if (flipped) Pair(7 - file, rank) else Pair(file, 7 - rank)
        }

        private fun isUci(value: String) = Regex("^[a-h][1-8][a-h][1-8][qrbn]?$").matches(value)
        private fun dp(value: Float): Float = value * resources.displayMetrics.density
    }
}

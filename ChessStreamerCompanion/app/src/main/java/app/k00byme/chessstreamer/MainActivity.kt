package app.k00byme.chessstreamer

import android.app.Activity
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

class MainActivity : Activity() {
    private lateinit var status: TextView
    private val projectionRequest = 4107

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = 0xFF080A0E.toInt()
        window.navigationBarColor = 0xFF080A0E.toInt()
        buildUi()
        refreshStatus()

        if (Build.VERSION.SDK_INT >= 33) {
            requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 4108)
        }
    }

    private fun buildUi() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(22), dp(28), dp(22), dp(24))
            setBackgroundColor(0xFF080A0E.toInt())
        }

        val title = TextView(this).apply {
            text = "CHESS STREAMER"
            textSize = 23f
            setTextColor(0xFFFFFFFF.toInt())
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
        }
        root.addView(title, matchWrap())

        val subtitle = TextView(this).apply {
            text = "Painel auxiliar + gravação somente da janela do Chess.com"
            textSize = 13f
            setTextColor(0xFF9CA3AF.toInt())
            gravity = Gravity.CENTER
            setPadding(0, dp(10), 0, dp(25))
        }
        root.addView(subtitle, matchWrap())

        status = TextView(this).apply {
            textSize = 13f
            setTextColor(0xFFE5E7EB.toInt())
            setPadding(dp(14), dp(14), dp(14), dp(14))
            setBackgroundColor(0xFF151A22.toInt())
        }
        root.addView(status, matchWrap())

        root.addView(actionButton("1. Permitir sobreposição") { requestOverlayPermission() }, buttonParams())
        root.addView(actionButton("2. Iniciar painel flutuante") { startOverlay() }, buttonParams())
        root.addView(actionButton("3. Gravar Chess.com (sem o painel)") { requestRecording() }, buttonParams())
        root.addView(actionButton("Parar gravação") { stopRecording() }, buttonParams())
        root.addView(actionButton("Fechar painel") { stopOverlay() }, buttonParams())

        val note = TextView(this).apply {
            text = "Ao iniciar a gravação, selecione a janela do Chess.com na caixa do Android. O painel flutuante pertence a este aplicativo e fica fora da captura de um único app."
            textSize = 12f
            setTextColor(0xFF9CA3AF.toInt())
            setPadding(0, dp(22), 0, 0)
        }
        root.addView(note, matchWrap())
        setContentView(root)
    }

    private fun actionButton(label: String, action: () -> Unit): Button =
        Button(this).apply {
            text = label
            isAllCaps = false
            textSize = 14f
            setOnClickListener { action() }
        }

    private fun requestOverlayPermission() {
        if (Settings.canDrawOverlays(this)) {
            refreshStatus()
            return
        }
        startActivity(
            Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))
        )
    }

    private fun startOverlay() {
        if (!Settings.canDrawOverlays(this)) {
            requestOverlayPermission()
            return
        }
        val intent = Intent(this, OverlayService::class.java).setAction(OverlayService.ACTION_START)
        if (Build.VERSION.SDK_INT >= 26) startForegroundService(intent) else startService(intent)
        refreshStatus()
    }

    private fun stopOverlay() {
        stopService(Intent(this, OverlayService::class.java))
        refreshStatus()
    }

    private fun requestRecording() {
        if (!Settings.canDrawOverlays(this)) {
            requestOverlayPermission()
            status.text = "Conceda a permissão de sobreposição antes de gravar."
            return
        }
        startOverlay()
        val manager = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        @Suppress("DEPRECATION")
        startActivityForResult(manager.createScreenCaptureIntent(), projectionRequest)
    }

    @Deprecated("Uses the system MediaProjection consent activity for broad Android compatibility")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != projectionRequest) return
        if (resultCode != RESULT_OK || data == null) {
            status.text = "Gravação cancelada. Nenhuma captura foi iniciada."
            return
        }

        val metrics = resources.displayMetrics
        val serviceIntent = Intent(this, ScreenRecordService::class.java).apply {
            action = ScreenRecordService.ACTION_START
            putExtra(ScreenRecordService.EXTRA_RESULT_CODE, resultCode)
            putExtra(ScreenRecordService.EXTRA_RESULT_DATA, data)
            putExtra(ScreenRecordService.EXTRA_WIDTH, metrics.widthPixels)
            putExtra(ScreenRecordService.EXTRA_HEIGHT, metrics.heightPixels)
            putExtra(ScreenRecordService.EXTRA_DENSITY, metrics.densityDpi)
        }
        if (Build.VERSION.SDK_INT >= 26) startForegroundService(serviceIntent) else startService(serviceIntent)
        status.text = "Gravação iniciada. Abra o Chess.com e mantenha o painel ativo."
    }

    private fun stopRecording() {
        startService(Intent(this, ScreenRecordService::class.java).setAction(ScreenRecordService.ACTION_STOP))
        status.text = "Solicitando encerramento da gravação…"
    }

    override fun onResume() {
        super.onResume()
        if (::status.isInitialized) refreshStatus()
    }

    private fun refreshStatus() {
        val overlay = Settings.canDrawOverlays(this)
        status.text = buildString {
            append("Sobreposição: ")
            append(if (overlay) "permitida" else "precisa de permissão")
            append("\nPacote esperado do jogo: com.chess")
            append("\nConexão: aguardando dados do Chess.com")
        }
    }

    private fun matchWrap() = LinearLayout.LayoutParams(
        LinearLayout.LayoutParams.MATCH_PARENT,
        LinearLayout.LayoutParams.WRAP_CONTENT
    )

    private fun buttonParams() = LinearLayout.LayoutParams(
        LinearLayout.LayoutParams.MATCH_PARENT,
        dp(54)
    ).apply { topMargin = dp(9) }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
}

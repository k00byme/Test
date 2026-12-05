package app.k00byme.chessstreamer

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ContentValues
import android.content.Intent
import android.content.pm.ServiceInfo
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.MediaRecorder
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.provider.MediaStore
import android.widget.Toast
import java.io.File
import java.io.FileInputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class ScreenRecordService : Service() {
    companion object {
        const val ACTION_START = "app.k00byme.chessstreamer.START_RECORDING"
        const val ACTION_STOP = "app.k00byme.chessstreamer.STOP_RECORDING"
        const val ACTION_RECORDING_STATE = "app.k00byme.chessstreamer.RECORDING_STATE"
        const val EXTRA_RESULT_CODE = "projection_result_code"
        const val EXTRA_RESULT_DATA = "projection_result_data"
        const val EXTRA_WIDTH = "capture_width"
        const val EXTRA_HEIGHT = "capture_height"
        const val EXTRA_DENSITY = "capture_density"
        private const val CHANNEL_ID = "chess_recording"
        private const val NOTIFICATION_ID = 7104
        private const val WAKE_LOCK_TAG = "ChessStreamer:ScreenRecording"
        private const val MAX_WAKE_LOCK_MS = 12L * 60L * 60L * 1000L
    }

    private var projection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var recorder: MediaRecorder? = null
    private var outputFile: File? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var isRecording = false
    private var finalized = false
    private var startedAtElapsed = 0L
    private val mainHandler = Handler(Looper.getMainLooper())

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> finishRecording("Gravação parada pelo usuário.")
            ACTION_START -> startCapture(intent)
        }
        // A MediaProjection token is single-use; a killed service must not silently
        // restart with an invalid token. The foreground service and wake lock keep
        // the current session alive while the user is recording.
        return START_NOT_STICKY
    }

    private fun startCapture(intent: Intent) {
        if (isRecording) {
            sendRecordingState(true, "Gravação já está ativa.")
            return
        }
        if (finalized) {
            stopSelf()
            return
        }

        val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, 0)
        @Suppress("DEPRECATION")
        val resultData = if (Build.VERSION.SDK_INT >= 33) {
            intent.getParcelableExtra(EXTRA_RESULT_DATA, Intent::class.java)
        } else {
            intent.getParcelableExtra(EXTRA_RESULT_DATA)
        }
        if (resultCode == 0 || resultData == null) {
            sendRecordingState(false, "A permissão de captura não foi recebida.")
            stopSelf()
            return
        }

        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(
                NOTIFICATION_ID,
                buildNotification(false),
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
            )
        } else {
            startForeground(NOTIFICATION_ID, buildNotification(false))
        }

        val width = intent.getIntExtra(EXTRA_WIDTH, resources.displayMetrics.widthPixels)
            .coerceAtLeast(2) and -2
        val height = intent.getIntExtra(EXTRA_HEIGHT, resources.displayMetrics.heightPixels)
            .coerceAtLeast(2) and -2
        val density = intent.getIntExtra(EXTRA_DENSITY, resources.displayMetrics.densityDpi)

        try {
            val folder = getExternalFilesDir(Environment.DIRECTORY_MOVIES) ?: filesDir
            if (!folder.exists() && !folder.mkdirs()) {
                throw IllegalStateException("Não foi possível criar a pasta de gravação.")
            }
            val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
            outputFile = File(folder, "ChessStreamer-$stamp.mp4")

            val mediaRecorder = if (Build.VERSION.SDK_INT >= 31) MediaRecorder(this) else MediaRecorder()
            recorder = mediaRecorder
            mediaRecorder.setVideoSource(MediaRecorder.VideoSource.SURFACE)
            mediaRecorder.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            mediaRecorder.setVideoEncoder(MediaRecorder.VideoEncoder.H264)
            mediaRecorder.setVideoSize(width, height)
            mediaRecorder.setVideoFrameRate(30)
            mediaRecorder.setVideoEncodingBitRate(
                (width.toLong() * height.toLong() * 3L).coerceIn(2_500_000L, 9_000_000L).toInt()
            )
            // Explicitly disable MediaRecorder's optional duration/file-size caps.
            mediaRecorder.setMaxDuration(0)
            mediaRecorder.setMaxFileSize(0L)
            mediaRecorder.setOnInfoListener { _, what, extra ->
                if (what == MediaRecorder.MEDIA_RECORDER_INFO_MAX_DURATION_REACHED ||
                    what == MediaRecorder.MEDIA_RECORDER_INFO_MAX_FILESIZE_REACHED) {
                    mainHandler.post {
                        finishRecording("O MediaRecorder sinalizou um limite inesperado ($what/$extra).")
                    }
                }
            }
            mediaRecorder.setOnErrorListener { _, what, extra ->
                mainHandler.post {
                    finishRecording("Falha no codificador de vídeo ($what/$extra).")
                }
            }
            mediaRecorder.setOutputFile(outputFile!!.absolutePath)
            mediaRecorder.prepare()

            val manager = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            projection = manager.getMediaProjection(resultCode, resultData)
                ?: throw IllegalStateException("O Android não iniciou a sessão de captura.")
            projection?.registerCallback(object : MediaProjection.Callback() {
                override fun onStop() {
                    mainHandler.post {
                        finishRecording(
                            "O Android encerrou a captura de tela. Isso pode ocorrer ao bloquear a tela, " +
                                "parar o compartilhamento pelo sistema ou iniciar outra captura.",
                            projectionAlreadyStopped = true
                        )
                    }
                }
            }, mainHandler)

            virtualDisplay = projection?.createVirtualDisplay(
                "ChessStreamerCapture",
                width,
                height,
                density,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                mediaRecorder.surface,
                null,
                mainHandler
            ) ?: throw IllegalStateException("O Android não criou o display virtual de gravação.")

            mediaRecorder.start()
            isRecording = true
            startedAtElapsed = android.os.SystemClock.elapsedRealtime()
            acquireRecordingWakeLock()
            sendRecordingState(true, "Gravação ativa.")
            getSystemService(NotificationManager::class.java)
                .notify(NOTIFICATION_ID, buildNotification(true))
        } catch (error: Throwable) {
            finishRecording("Falha ao iniciar gravação: ${error.message ?: error.javaClass.simpleName}.")
            Toast.makeText(
                this,
                "Falha ao iniciar gravação: ${error.message ?: "erro desconhecido"}",
                Toast.LENGTH_LONG
            ).show()
        }
    }

    private fun acquireRecordingWakeLock() {
        runCatching {
            val power = getSystemService(POWER_SERVICE) as PowerManager
            wakeLock = power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "$packageName:$WAKE_LOCK_TAG").apply {
                setReferenceCounted(false)
                acquire(MAX_WAKE_LOCK_MS)
            }
        }
    }

    private fun releaseRecordingWakeLock() {
        val lock = wakeLock
        wakeLock = null
        if (lock != null && lock.isHeld) runCatching { lock.release() }
    }

    private fun finishRecording(reason: String, projectionAlreadyStopped: Boolean = false) {
        if (finalized) return
        finalized = true
        val wasRecording = isRecording
        isRecording = false

        var recorderStopped = true
        if (wasRecording) {
            val stopResult = runCatching { recorder?.stop() }
            recorderStopped = stopResult.isSuccess
        }
        runCatching { virtualDisplay?.release() }
        virtualDisplay = null
        runCatching { recorder?.reset() }
        runCatching { recorder?.release() }
        recorder = null

        if (!projectionAlreadyStopped) runCatching { projection?.stop() }
        projection = null
        releaseRecordingWakeLock()

        val durationSeconds = if (startedAtElapsed > 0L) {
            ((android.os.SystemClock.elapsedRealtime() - startedAtElapsed) / 1000L).coerceAtLeast(0L)
        } else 0L
        sendRecordingState(
            false,
            "$reason Duração: ${durationSeconds / 60}m ${durationSeconds % 60}s."
        )

        val file = outputFile
        if (file != null && file.exists() && file.length() > 1024L) {
            val saved = runCatching { saveToMovies(file) }.getOrNull()
            if (saved != null) {
                file.delete()
                Toast.makeText(
                    applicationContext,
                    "Vídeo salvo em Filmes/ChessStreamer (${durationSeconds / 60} min).",
                    Toast.LENGTH_LONG
                ).show()
            } else {
                Toast.makeText(
                    applicationContext,
                    "Não foi possível mover o vídeo. Arquivo temporário preservado em: ${file.absolutePath}",
                    Toast.LENGTH_LONG
                ).show()
            }
        } else {
            file?.delete()
            if (wasRecording && !recorderStopped) {
                Toast.makeText(applicationContext, "A gravação foi interrompida antes de finalizar o MP4.", Toast.LENGTH_LONG).show()
            }
        }

        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun saveToMovies(source: File): Uri? {
        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, "ChessStreamer-$stamp.mp4")
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/ChessStreamer")
            put(MediaStore.Video.Media.IS_PENDING, 1)
        }
        val collection = MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val uri = contentResolver.insert(collection, values) ?: return null
        try {
            contentResolver.openOutputStream(uri)?.use { output ->
                FileInputStream(source).use { input -> input.copyTo(output) }
            } ?: throw IllegalStateException("Não foi possível abrir o arquivo de destino.")
            val ready = ContentValues().apply {
                put(MediaStore.Video.Media.IS_PENDING, 0)
            }
            contentResolver.update(uri, ready, null, null)
            return uri
        } catch (error: Throwable) {
            contentResolver.delete(uri, null, null)
            throw error
        }
    }

    private fun sendRecordingState(active: Boolean, message: String) {
        sendBroadcast(
            Intent(ACTION_RECORDING_STATE)
                .setPackage(packageName)
                .putExtra("recording", active)
                .putExtra("message", message)
        )
    }

    private fun buildNotification(active: Boolean): Notification {
        val stopIntent = Intent(this, ScreenRecordService::class.java).setAction(ACTION_STOP)
        val stopPending = PendingIntent.getService(
            this,
            7105,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val openPending = PendingIntent.getActivity(
            this,
            7106,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val builder = if (Build.VERSION.SDK_INT >= 26) {
            Notification.Builder(this, CHANNEL_ID)
        } else {
            Notification.Builder(this)
        }
        return builder
            .setSmallIcon(android.R.drawable.presence_video_online)
            .setContentTitle(if (active) "Gravando Chess.com" else "Iniciando gravação")
            .setContentText(if (active) "Captura ativa • duração livre" else "Preparando a captura escolhida no Android")
            .setContentIntent(openPending)
            .setOngoing(active)
            .setWhen(if (startedAtElapsed > 0L) System.currentTimeMillis() -
                (android.os.SystemClock.elapsedRealtime() - startedAtElapsed) else System.currentTimeMillis())
            .setUsesChronometer(active)
            .addAction(Notification.Action.Builder(null, "Parar gravação", stopPending).build())
            .build()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "Gravação Chess Streamer", NotificationManager.IMPORTANCE_LOW)
            )
        }
    }

    override fun onDestroy() {
        if (!finalized) finishRecording("O serviço de gravação foi encerrado.")
        releaseRecordingWakeLock()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}

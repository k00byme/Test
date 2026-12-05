package app.k00byme.chessstreamer

import android.app.Activity
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings

/**
 * Transparent host for Android's one-time MediaProjection consent UI.
 * It is launched by the floating panel, so recording can start without opening
 * the companion's full-screen settings screen over Chess.com.
 */
class CaptureConsentActivity : Activity() {
    companion object {
        private const val REQUEST_CAPTURE = 0xC57
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.setBackgroundDrawableResource(android.R.color.transparent)
        window.setDimAmount(0f)
        window.setLayout(1, 1)

        if (!Settings.canDrawOverlays(this)) {
            finish()
            return
        }

        val manager = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        @Suppress("DEPRECATION")
        startActivityForResult(manager.createScreenCaptureIntent(), REQUEST_CAPTURE)
        overridePendingTransition(0, 0)
    }

    @Deprecated("The system MediaProjection consent flow returns its one-use result through this callback.")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQUEST_CAPTURE) return

        if (resultCode != RESULT_OK || data == null) {
            sendRecordingState(false, "Permissão de gravação cancelada.")
            finish()
            overridePendingTransition(0, 0)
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

        try {
            if (Build.VERSION.SDK_INT >= 26) startForegroundService(serviceIntent)
            else startService(serviceIntent)
        } catch (error: Throwable) {
            sendRecordingState(false, "Não foi possível iniciar: ${error.message ?: "erro"}")
        }
        finish()
        overridePendingTransition(0, 0)
    }

    private fun sendRecordingState(active: Boolean, message: String) {
        sendBroadcast(
            Intent(ScreenRecordService.ACTION_RECORDING_STATE)
                .setPackage(packageName)
                .putExtra("recording", active)
                .putExtra("message", message)
        )
    }
}

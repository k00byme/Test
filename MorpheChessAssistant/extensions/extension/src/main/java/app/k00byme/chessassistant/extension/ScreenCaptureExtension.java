package app.k00byme.chessassistant.extension;

import android.view.Window;
import android.view.WindowManager;

/**
 * Small, game-window-scoped helper used by the independent screen-capture
 * Morphe patch. It removes FLAG_SECURE only; all other window flags remain.
 */
public final class ScreenCaptureExtension {
    private static final int FLAG_SECURE = 0x00002000;

    private ScreenCaptureExtension() {
    }

    public static void clearSecureFlag(Window window) {
        if (window == null) return;

        try {
            window.clearFlags(FLAG_SECURE);

            // Keep the LayoutParams snapshot in sync on OEM Window
            // implementations that defer or reapply the flag.
            WindowManager.LayoutParams attributes = window.getAttributes();
            if (attributes != null && (attributes.flags & FLAG_SECURE) != 0) {
                attributes.flags &= ~FLAG_SECURE;
                window.setAttributes(attributes);
            }
        } catch (Throwable ignored) {
            // A failed cleanup must not crash the game activity.
        }
    }
}

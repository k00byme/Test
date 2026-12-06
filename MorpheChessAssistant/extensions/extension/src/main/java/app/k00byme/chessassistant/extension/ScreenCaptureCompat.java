package app.k00byme.chessassistant.extension;

import android.app.Activity;
import android.view.Window;
import android.view.WindowManager;

/**
 * Removes FLAG_SECURE only from the live online-game Activity.
 *
 * The Morphe patch invokes this helper after the Activity lifecycle callbacks,
 * allowing the user's Android screenshot and screen-recording tools to capture
 * the visible Chess.com board.
 */
public final class ScreenCaptureCompat {
    private ScreenCaptureCompat() {
    }

    public static void clearSecureFlag(Activity activity) {
        if (activity == null) {
            return;
        }

        Window window = activity.getWindow();
        if (window != null) {
            window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE);
        }
    }
}

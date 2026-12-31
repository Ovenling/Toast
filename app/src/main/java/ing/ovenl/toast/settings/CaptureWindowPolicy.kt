package ing.ovenl.toast.settings

import android.view.Window
import android.view.WindowManager
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.PopupProperties
import androidx.compose.ui.window.SecureFlagPolicy

/** Fixed app policy: never request screenshot prevention, even before storage is available.
 * Device-owner/OEM restrictions remain outside this app's control. */
fun allowWindowCapture(window:Window) { window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE) }

// An explicit full-width native window avoids platform min-width negotiation; ToastAlertDialog
// owns the inset, centered surface and maximum width.
fun captureDialogProperties(dismissOnBackPress:Boolean=true,dismissOnClickOutside:Boolean=true):DialogProperties =
    DialogProperties(dismissOnBackPress=dismissOnBackPress,dismissOnClickOutside=dismissOnClickOutside,
        securePolicy=SecureFlagPolicy.SecureOff,usePlatformDefaultWidth=false)

fun capturePopupProperties():PopupProperties = PopupProperties(focusable=true,securePolicy=SecureFlagPolicy.SecureOff)

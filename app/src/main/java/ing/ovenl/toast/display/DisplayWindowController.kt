package ing.ovenl.toast.display

import android.app.Activity
import android.content.pm.ActivityInfo
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import ing.ovenl.toast.model.Destination
import androidx.core.view.WindowCompat

enum class WindowOrientation { FullUser, Locked }
data class DisplayWindowPolicy(val orientation: WindowOrientation, val active: Boolean, val brightness: Float?, val edgeToEdge: Boolean=false, val immersive: Boolean=false)

/** Fullscreen preparation/display hold the window; the sign's own sensor rotates its content. */
internal fun windowPolicy(destination: Destination, resumed: Boolean, screenInteractive: Boolean,
                          sessionExists: Boolean, preparing: Boolean=false,
                          increaseScreenBrightness: Boolean=true): DisplayWindowPolicy {
    val display=destination==Destination.Display && sessionExists
    val fullscreen=display || preparing
    val active=display && resumed && screenInteractive
    return DisplayWindowPolicy(if(fullscreen) WindowOrientation.Locked else WindowOrientation.FullUser,active,
        if(active && increaseScreenBrightness) 1f else null,edgeToEdge=fullscreen,
        immersive=active || (preparing && resumed && screenInteractive))
}

internal fun orientationAfterDisposal(changingConfigurations: Boolean,fullscreen: Boolean): WindowOrientation? =
    if(changingConfigurations && fullscreen) null else WindowOrientation.FullUser

internal fun controlsTimeoutMillis(touchExploration: Boolean, accessibilityFocus: Boolean,
                                   recommendedTimeoutMillis: Int): Long? =
    if(touchExploration || accessibilityFocus) null else maxOf(3000,recommendedTimeoutMillis).toLong()

/** Owns no wake lock, service, global setting or permission. All overrides are window-local. */
class DisplayWindowController(private val activity: Activity): AutoCloseable {
    private val window=activity.window
    // PhoneWindow.getInsetsController requires its DecorView, even before content is attached.
    private val decor=window.decorView
    private val previousBrightness=window.attributes.screenBrightness
    private val previousKeepOn=window.attributes.flags and WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON!=0
    private val previousBarBehavior=window.insetsController?.systemBarsBehavior
    private val previousBarVisibility=decor.rootWindowInsets?.let {
        it.isVisible(WindowInsets.Type.statusBars()) to it.isVisible(WindowInsets.Type.navigationBars())
    }
    private var fullscreen=false
    private var active=false
    private var closed=false

    fun update(destination: Destination, resumed: Boolean, screenInteractive: Boolean,
               sessionExists: Boolean, preparing: Boolean=false,increaseScreenBrightness: Boolean=true) {
        if(closed) return
        val policy=windowPolicy(destination,resumed,screenInteractive,sessionExists,preparing,increaseScreenBrightness)
        fullscreen=policy.orientation==WindowOrientation.Locked
        // Freeze the entry rotation, including landscape, without competing with sign sensing.
        val orientation=if(fullscreen) ActivityInfo.SCREEN_ORIENTATION_LOCKED else ActivityInfo.SCREEN_ORIENTATION_FULL_USER
        if(activity.requestedOrientation!=orientation) activity.requestedOrientation=orientation
        // Keep geometry edge-to-edge across a live session's temporary interruptions.
        WindowCompat.setDecorFitsSystemWindows(window,!policy.edgeToEdge)
        if(policy.active) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.attributes=window.attributes.apply { screenBrightness=policy.brightness ?: previousBrightness }
        if(policy.immersive) {
            window.insetsController?.apply {
                systemBarsBehavior=WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                hide(WindowInsets.Type.systemBars())
            }
        } else if(active) restoreBars()
        active=policy.immersive
    }

    private fun restoreBars() {
        window.insetsController?.apply {
            previousBarBehavior?.let { systemBarsBehavior=it }
            val (status,navigation)=previousBarVisibility ?: (true to true)
            if(status) show(WindowInsets.Type.statusBars()) else hide(WindowInsets.Type.statusBars())
            if(navigation) show(WindowInsets.Type.navigationBars()) else hide(WindowInsets.Type.navigationBars())
        }
    }

    override fun close() {
        if(closed) return
        closed=true
        if(previousKeepOn) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.attributes=window.attributes.apply { screenBrightness=previousBrightness }
        restoreBars()
        // The retained fullscreen route's replacement Activity locks before composition.
        // Restoring FULL_USER here would send a contradictory request during its recreation.
        if(orientationAfterDisposal(activity.isChangingConfigurations,fullscreen)!=null) {
            // A recreated Activity can inherit LOCKED. Never restore that stale fullscreen policy.
            activity.requestedOrientation=ActivityInfo.SCREEN_ORIENTATION_FULL_USER
            WindowCompat.setDecorFitsSystemWindows(window,true)
        }
    }
}

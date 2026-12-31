package ing.ovenl.toast.display

import android.app.Application
import android.content.pm.ActivityInfo
import android.hardware.Sensor
import android.hardware.SensorManager
import android.view.Surface
import androidx.compose.ui.geometry.Rect
import androidx.test.core.app.ApplicationProvider
import ing.ovenl.toast.DisplaySession
import ing.ovenl.toast.MainActivity
import ing.ovenl.toast.model.SignSnapshot
import ing.ovenl.toast.themes.ThemeCatalog
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowSensor

/** Real Activity/controller/source boundary. No sensor event or forced rotation after Show.
 * Host-native tests do not assert Samsung hardware or IME/compositor timing. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk=[36],qualifiers="w400dp-h800dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class FreshShowOrientationHostTest {
    private var previousContextMode:String?=null
    private val bounds=Rect(0f,0f,400f,800f)

    @Before fun prepareHost() {
        previousContextMode=System.setProperty("robolectric.createActivityContexts","true")
        val app=ApplicationProvider.getApplicationContext<Application>()
        shadowOf(app).grantPermissions("${app.packageName}.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION")
        shadowOf(app.getSystemService(SensorManager::class.java)).addSensor(ShadowSensor.newInstance(Sensor.TYPE_ACCELEROMETER))
    }
    @After fun restoreHost() {
        previousContextMode?.let { System.setProperty("robolectric.createActivityContexts",it) }
            ?: System.clearProperty("robolectric.createActivityContexts")
    }

    @Test fun fresh_show_uses_each_actual_window_rotation_without_waiting_for_a_sensor_event() {
        val host=Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            val activity=host.get()
            for(rotation in listOf(Surface.ROTATION_0,Surface.ROTATION_90,Surface.ROTATION_180,Surface.ROTATION_270)) {
                // Model how the editor was already held before Show; never rotate to release it.
                shadowOf(activity.display!!).setRotation(rotation)
                activity.navigation.prepare(rotation.toLong()+1)
                activity.refreshWindowState()
                val geometry=activity.currentDisplayGeometry(bounds)
                assertEquals(ActivityInfo.SCREEN_ORIENTATION_LOCKED,activity.requestedOrientation)
                assertEquals(rotation*90,geometry.windowDegrees)
                assertEquals("Fresh Show must immediately have the held window's orientation",rotation*90,geometry.physicalDegrees)
                assertEquals(0,rotationTransform(geometry.physicalDegrees!!,geometry.windowDegrees,bounds).rotationDegrees)
                activity.exitDisplay(); activity.refreshWindowState()
                assertNull("An exited session cannot seed the editor or a later Show",activity.currentDisplayGeometry(bounds).physicalDegrees)
            }
        } finally { host.pause().stop().destroy() }
    }

    @Test fun cancelled_preparation_and_repeated_show_do_not_require_motion_or_reuse_a_stale_cardinal() {
        val host=Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            val activity=host.get()
            repeat(3) { index ->
                activity.navigation.prepare(index.toLong()+1)
                activity.refreshWindowState()
                assertEquals(0,activity.currentDisplayGeometry(bounds).physicalDegrees)
                val context=requireNotNull(activity.navigation.orientationContext(activity.display!!.displayId))
                assertTrue(activity.navigation.retainPhysicalOrientation(context,90))
                activity.exitDisplay(); activity.refreshWindowState()
                assertNull(activity.currentDisplayGeometry(bounds).physicalDegrees)
                assertEquals(ActivityInfo.SCREEN_ORIENTATION_FULL_USER,activity.requestedOrientation)
            }
        } finally { host.pause().stop().destroy() }
    }

    @Test fun recreation_preserves_an_accepted_sensor_cardinal_instead_of_replacing_it_with_window_rotation() {
        val host=Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            val activity=host.get()
            activity.navigation.activate(DisplaySession(SignSnapshot("00427",ThemeCatalog.classic),id=42))
            activity.refreshWindowState()
            val context=requireNotNull(activity.navigation.orientationContext(activity.display!!.displayId))
            assertTrue(activity.navigation.retainPhysicalOrientation(context,90))
            host.recreate()
            assertEquals(0,host.get().currentDisplayGeometry(bounds).windowDegrees)
            assertEquals(90,host.get().currentDisplayGeometry(bounds).physicalDegrees)
        } finally { host.pause().stop().destroy() }
    }
}

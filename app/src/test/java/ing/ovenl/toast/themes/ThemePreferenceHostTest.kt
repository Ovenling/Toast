package ing.ovenl.toast.themes

import android.content.Context
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.ui.MotionDurationScale
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ThemePreferenceHostTest {
    @Test fun default_frame_clock_progresses_under_zero_scale_and_battery_saver() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val power = context.getSystemService(PowerManager::class.java)
        Shadows.shadowOf(power).setIsPowerSaveMode(true)
        Settings.Global.putFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
        assertTrue(power.isPowerSaveMode)
        assertEquals(0f, Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE))
        val clock = ThemeClock()
        val frameClock = BroadcastFrameClock()
        val duration = object: MotionDurationScale { override val scaleFactor = 0f }
        val times = mutableListOf<Long>()
        backgroundScope.launch(frameClock + duration) { clock.frames(flowOf(true), flowOf(false)).collect(times::add) }
        runCurrent(); frameClock.sendFrame(1_000_000_000); runCurrent(); frameClock.sendFrame(1_040_000_000); runCurrent()
        assertEquals(listOf(0L, 40_000_000L), times)
    }
}

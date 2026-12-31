package ing.ovenl.toast.display

import android.content.pm.ActivityInfo
import android.view.WindowManager
import androidx.activity.compose.setContent
import androidx.compose.runtime.*
import androidx.compose.ui.geometry.Rect
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.platform.testTag
import java.util.concurrent.atomic.AtomicInteger
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.lifecycle.Lifecycle
import androidx.test.platform.app.InstrumentationRegistry
import ing.ovenl.toast.MainActivity
import ing.ovenl.toast.ToastApp
import ing.ovenl.toast.model.*
import ing.ovenl.toast.policy.InputPolicy
import ing.ovenl.toast.text.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

/** Compiles in cloud; requires API 30 and a current large-screen runtime for execution. */
@OptIn(ExperimentalTestApi::class)
class DisplayLifecycleTest {
    @get:Rule val compose=createAndroidComposeRule<MainActivity>()
    private fun screenOn(activity: MainActivity)=activity.window.attributes.flags and WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON!=0

    @Test fun entering_leaving_background_lock_and_resume_scope_window_flags() {
        compose.activityRule.scenario.onActivity { activity ->
            DisplayWindowController(activity).use { controller ->
                controller.update(Destination.Display,true,true,true)
                assertTrue(screenOn(activity))
                assertEquals(ActivityInfo.SCREEN_ORIENTATION_LOCKED,activity.requestedOrientation)
                assertEquals(1f,activity.window.attributes.screenBrightness)
                controller.update(Destination.Display,false,true,true)
                assertFalse(screenOn(activity))
                assertEquals(ActivityInfo.SCREEN_ORIENTATION_LOCKED,activity.requestedOrientation)
                controller.update(Destination.Display,true,false,true) // Explicit-lock input.
                assertFalse(screenOn(activity))
                assertEquals(ActivityInfo.SCREEN_ORIENTATION_LOCKED,activity.requestedOrientation)
                controller.update(Destination.Display,true,true,true)
                assertTrue(screenOn(activity))
                controller.update(Destination.Editor,true,true,false)
                assertFalse(screenOn(activity))
                assertEquals(ActivityInfo.SCREEN_ORIENTATION_FULL_USER,activity.requestedOrientation)
            }
        }
    }
    @Test fun ordinary_routes_and_missing_session_never_keep_awake() {
        compose.activityRule.scenario.onActivity { activity ->
            DisplayWindowController(activity).use { controller ->
                for(destination in Destination.entries.filter { it!=Destination.Display }) {
                    controller.update(destination,true,true,true)
                    assertFalse(screenOn(activity))
                    assertEquals(ActivityInfo.SCREEN_ORIENTATION_FULL_USER,activity.requestedOrientation)
                }
                controller.update(Destination.Display,true,true,false)
                assertFalse(screenOn(activity))
            }
        }
    }
    @Test fun fixed_window_request_does_not_change_the_test_devices_rotation_lock() {
        // Run the class once with system auto-rotate on and once with it locked.
        // Optional instrumentation arg expectedAutoRotate=0/1 verifies the preconfigured device.
        val autoRotate=android.provider.Settings.System.getInt(compose.activity.contentResolver,
            android.provider.Settings.System.ACCELEROMETER_ROTATION,0)
        androidx.test.platform.app.InstrumentationRegistry.getArguments().getString("expectedAutoRotate")?.let {
            assertEquals(it.toInt(),autoRotate)
        }
        compose.activityRule.scenario.onActivity { activity ->
            DisplayWindowController(activity).use { controller ->
                controller.update(Destination.Display,true,true,true)
                assertEquals(ActivityInfo.SCREEN_ORIENTATION_LOCKED,activity.requestedOrientation)
                controller.update(Destination.Editor,true,true,false)
                assertEquals(ActivityInfo.SCREEN_ORIENTATION_FULL_USER,activity.requestedOrientation)
            }
        }
        assertEquals(autoRotate,android.provider.Settings.System.getInt(compose.activity.contentResolver,
            android.provider.Settings.System.ACCELEROMETER_ROTATION,0))
    }
    @Test fun disposal_restores_window_local_brightness_and_ordinary_policy() {
        compose.activityRule.scenario.onActivity { activity ->
            val initial=activity.window.attributes.screenBrightness
            val controller=DisplayWindowController(activity)
            controller.update(Destination.Display,true,true,true)
            controller.close()
            controller.close() // Idempotent disposal.
            assertFalse(screenOn(activity))
            assertEquals(initial,activity.window.attributes.screenBrightness)
            assertEquals(ActivityInfo.SCREEN_ORIENTATION_FULL_USER,activity.requestedOrientation)
        }
    }
    @Test fun permission_free_entry_and_back_restore_exact_editor_draft() {
        installDisplayFixture()
        compose.onNodeWithTag("message-input").performTextReplacement(" 007\n\nCafe\u0301 ")
        enterFixture()
        InstrumentationRegistry.getInstrumentation().runOnMainSync { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.onNodeWithTag("message-input").assertTextEquals(" 007\n\nCafe\u0301 ")
        compose.activityRule.scenario.onActivity { assertFalse(screenOn(it)) }
        val permissions=compose.activity.packageManager.getPackageInfo(compose.activity.packageName,android.content.pm.PackageManager.GET_PERMISSIONS).requestedPermissions.orEmpty()
        assertFalse(permissions.contains("android.permission.WAKE_LOCK"))
        assertFalse(permissions.contains("android.permission.WRITE_SETTINGS"))
        assertFalse(permissions.contains("android.permission.INTERNET"))
    }
    @Test fun escape_exits_and_display_has_explicit_accessible_exit_action() {
        installDisplayFixture(); enterFixture()
        compose.onNodeWithTag("display-root").assert(SemanticsMatcher("explicit exit accessibility action") { node ->
            node.config.getOrNull(androidx.compose.ui.semantics.SemanticsActions.CustomActions)?.any { it.label=="Exit display" }==true
        })
        compose.onNodeWithTag("display-controls").assertDoesNotExist()
        compose.onNodeWithTag("display-root").performKeyInput { pressKey(androidx.compose.ui.input.key.Key.Escape) }
        compose.onNodeWithTag("message-input").assertExists()
        compose.activityRule.scenario.onActivity { assertFalse(screenOn(it)) }
    }
    @Test fun deliberate_motion_pause_preserves_the_active_display_session() {
        compose.mainClock.autoAdvance=false
        installDisplayFixture(animated=true)
        compose.runOnIdle { compose.activity.navigation.show(admitted) }
        compose.mainClock.advanceTimeByFrame()
        compose.waitForIdle()
        performDisplayAction("Pause motion")
        compose.mainClock.advanceTimeByFrame()
        compose.activityRule.scenario.onActivity { activity ->
            assertTrue(activity.navigation.session!!.motionPaused)
            assertTrue(screenOn(activity))
        }
        performDisplayAction("Resume motion")
        compose.mainClock.advanceTimeByFrame()
        compose.activityRule.scenario.onActivity { assertFalse(it.navigation.session!!.motionPaused) }
    }
    @Test fun live_display_survives_configuration_recreation_but_fresh_state_does_not() {
        installDisplayFixture(); enterFixture()
        compose.activityRule.scenario.recreate()
        compose.waitForIdle()
        compose.activityRule.scenario.onActivity {
            assertEquals(Destination.Display,it.navigation.destination)
            assertNotNull(it.navigation.session)
            assertEquals(ActivityInfo.SCREEN_ORIENTATION_LOCKED,it.requestedOrientation)
        }
        assertEquals(Destination.Editor,ing.ovenl.toast.ToastNavigationState().destination)
    }
    @Test fun activity_background_stops_actual_playback_and_resume_restores_visible_sign() {
        installDisplayFixture(animated=true); enterFixture()
        compose.onNodeWithTag("display-sign").assertIsDisplayed()
        compose.mainClock.autoAdvance=false
        compose.mainClock.advanceTimeBy(100)
        compose.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        var stopped=0L
        compose.activityRule.scenario.onActivity {
            assertFalse(screenOn(it)); assertNotNull(it.navigation.session); assertFalse(it.displayActive)
            stopped=it.navigation.session!!.playback.clock.elapsedNanos
        }
        compose.mainClock.advanceTimeBy(1_000)
        compose.activityRule.scenario.onActivity { assertEquals(stopped,it.navigation.session!!.playback.clock.elapsedNanos) }
        compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        compose.mainClock.advanceTimeBy(100)
        compose.onNodeWithTag("display-sign").assertIsDisplayed()
        compose.activityRule.scenario.onActivity {
            assertNotNull(it.navigation.session); assertTrue(it.displayActive); assertTrue(screenOn(it))
            assertTrue(it.navigation.session!!.playback.clock.elapsedNanos>stopped)
        }
    }
    @Test fun all_rotation_pairs_keep_the_same_safe_geometry_without_double_rotation() {
        for(physical in listOf(0,90,180,270)) for(window in listOf(0,90,180,270)) {
            val transform=rotationTransform(physical,window,Rect(0f,0f,1000f,1600f))
            assertEquals(physical,(window+transform.rotationDegrees)%360)
            val viewport=SafeAreaPolicy.resolveTransformed(transform,EdgeInsets(20f,30f,40f,50f),Rect(480f,0f,520f,1600f),
                transform.logicalToWindow(Rect(0f,transform.logicalBoundsPx.height-80f,transform.logicalBoundsPx.width,transform.logicalBoundsPx.height)),16f,0f,physical)
            assertNotNull(viewport)
            assertTrue(transform.logicalBoundsPx.encloses(viewport!!.inkLimitRectPx))
        }
    }

    @Test fun same_size_insets_changed_after_composition_suppress_the_old_foreground_at_draw() {
        var raw by mutableStateOf(EdgeInsets(0f,0f,0f,0f))
        val draws=AtomicInteger()
        var expected by mutableStateOf<DisplayGeometry?>(null)
        var changeInPlacement by mutableStateOf(false)
        compose.runOnIdle { compose.activity.setContent {
            Box(Modifier.fillMaxSize().background(Color.Black).layout { measurable,constraints ->
                val child=measurable.measure(constraints)
                layout(child.width,child.height) {
                    if(changeInPlacement) raw=EdgeInsets(0f,0f,child.width/3f,0f)
                    child.place(0,0)
                }
            }) {
                FrameGeometryLayer(expected,{ bounds -> DisplayGeometry(bounds,raw,null,0,0,1f,1f) },
                    { observed -> if(expected==null) expected=observed }) {
                    Box(Modifier.fillMaxSize().background(Color.White).drawWithContent { draws.incrementAndGet(); drawContent() })
                }
            }
        } }
        compose.waitUntil(5000) { draws.get()>0 }
        val before=draws.get()
        compose.runOnIdle { changeInPlacement=true }
        compose.waitForIdle()
        assertEquals("An old geometry child must not draw after the placement-phase inset mutation",before,draws.get())
    }
    @Test fun display_stays_buttonless_and_double_tap_exits_with_hinges_and_quarter_turns() {
        for(physical in listOf(0,90,180,270)) for(animated in listOf(false,true)) {
            var exited=false
            compose.runOnIdle { compose.activity.setContent {
                CompositionLocalProvider(LocalDensity provides Density(1f,1f)) {
                    DisplayScreen(SignSnapshot("007",ThemeSnapshot(motion=MotionSpec(enabled=animated))),physical,0,false,true,
                        onExit={ exited=true },readFrameGeometry={ bounds -> DisplayGeometry(bounds,EdgeInsets(0f,0f,0f,0f),
                            Rect(bounds.width*.46f,0f,bounds.width*.54f,bounds.height),physical,0,1f,1f) })
                }
            } }
            compose.onNodeWithTag("display-controls").assertDoesNotExist()
            compose.onNodeWithText("Edit").assertDoesNotExist()
            compose.onNodeWithText("Pause motion").assertDoesNotExist()
            compose.onNodeWithTag("display-root").performTouchInput { doubleClick() }
            compose.runOnIdle { assertTrue(exited) }
        }
    }
    @Test fun configuration_retained_activity_seed_stays_usable_for_flat_replacement_input() {
        installDisplayFixture(); enterFixture()
        compose.activityRule.scenario.moveToState(Lifecycle.State.CREATED) // No physical callbacks can supersede the fixture.
        var retainedId=0L
        compose.activityRule.scenario.onActivity { activity ->
            val context=activity.navigation.orientationContext(activity.display!!.displayId)!!
            retainedId=context.sessionId
            assertTrue(activity.navigation.retainPhysicalOrientation(context,90))
        }
        compose.activityRule.scenario.recreate()
        compose.activityRule.scenario.onActivity { activity ->
            val context=activity.navigation.orientationContext(activity.display!!.displayId)!!
            assertEquals(retainedId,context.sessionId)
            val seed=activity.navigation.orientationSeed(context)
            assertEquals(90,seed)
            assertEquals(90,activity.currentDisplayGeometry(Rect(0f,0f,600f,800f)).physicalDegrees)
            val input=object: OrientationInput {
                override val available=true
                override var onReading: (Int) -> Unit={}
                override fun setActive(value: Boolean) { if(value) onReading(-1) } // Explicit flat fixture.
                override fun close()=Unit
            }
            PhysicalRotationController(input,seed,{}).use { replacement ->
                replacement.setActive(true)
                assertEquals(90,replacement.orientation.value)
            }
        }
    }
    @Test fun known_orientation_does_not_ask_for_upright_reading_while_new_hardware_geometry_is_pending() {
        compose.runOnIdle { compose.activity.setContent {
            DisplayScreen(SignSnapshot("007",ThemeSnapshot()),90,0,true,true,onExit={},readFrameGeometry={ bounds ->
                DisplayGeometry(bounds,EdgeInsets(0f,0f,0f,0f),null,90,0,1f,1f,geometryReady=false)
            })
        } }
        compose.waitForIdle()
        compose.onNodeWithText("Hold this device upright to detect its physical orientation.").assertDoesNotExist()
    }
    @Test fun immediate_sensor_orientation_survives_resume_and_flat_recreation() {
        val first=SensorOrientationLifecycle(); first.setActive(true); first.reading(270)
        assertEquals(90,first.orientation)
        first.setActive(false); first.setActive(true)
        assertEquals(90,first.orientation)
        val memory=SessionOrientationMemory(); val context=OrientationContext(1,0)
        memory.bind(context); memory.record(context,first.orientation!!)
        val replacement=SensorOrientationLifecycle(memory.bind(context))
        replacement.setActive(true); replacement.reading(-1)
        assertEquals(90,replacement.orientation)
        assertNull(memory.bind(OrientationContext(2,0)))
    }

    private lateinit var admitted: AdmissionResult
    private fun installDisplayFixture(animated: Boolean=false) {
        // This fixture supplies a known sensor reading. It does not stand in for physical-device evidence.
        compose.runOnIdle { compose.activity.setContent {
            val measurer=rememberTextMeasurer(cacheSize=0)
            ToastApp(InputPolicy(),AndroidTextBoundaries(),compose.activity.navigation,physicalDegrees=0,orientationAvailable=true,
                active=compose.activity.displayActive,onDestinationChanged={ compose.activity.refreshWindowState() },onExit={ compose.activity.exitDisplay(it) })
            LaunchedEffect(measurer) {
                val sign=SignSnapshot(" 007\n\nCafe\u0301 ",ThemeSnapshot(typography=Typography(maxSizeSp=48f),motion=MotionSpec(enabled=animated)))
                admitted=kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                    SignAdmission(ComposeSignFitter(measurer,FontResolver(compose.activity))).evaluate(
                        FitRequest(sign,SafeViewport(Rect(0f,0f,600f,800f),Rect(0f,0f,600f,800f),0),1,1f,1f,"en-US"))
                }
            }
        }
        }
        compose.waitUntil(30000) { ::admitted.isInitialized }
        assertTrue(admitted.canShow)
    }
    private fun performDisplayAction(label:String) {
        val action=compose.onNodeWithTag("display-root").fetchSemanticsNode().config[
            androidx.compose.ui.semantics.SemanticsActions.CustomActions].first { it.label==label }
        compose.runOnIdle { assertTrue(action.action()) }
        if(!compose.mainClock.autoAdvance) compose.mainClock.advanceTimeByFrame()
    }
    private fun enterFixture() {
        compose.runOnIdle { compose.activity.navigation.show(admitted) }
        compose.waitForIdle()
    }
}

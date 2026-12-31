package ing.ovenl.toast.themes

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import ing.ovenl.toast.data.PersonalTheme
import ing.ovenl.toast.history.HistoryThemeThumbnail
import ing.ovenl.toast.model.SignSnapshot
import ing.ovenl.toast.ui.ToastChrome
import ing.ovenl.toast.ui.ToastChromeTheme
import kotlinx.coroutines.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Compare native-rendered row miniatures with independently named saved-sign references. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk=[36],qualifiers="w393dp-h850dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ThemeListNamePreviewHostTest {
    @get:Rule val compose=createComposeRule()
    private val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
    private val owner=ThemeEditorViewModel(ThemeEditorViewModelTest.Personal(),scope)
    private lateinit var view:View
    @After fun cleanup() {scope.cancel()}

    private fun content(body:@Composable ColumnScope.()->Unit) {
        compose.setContent {
            view=LocalView.current
            CompositionLocalProvider(LocalDensity provides Density(1f)) {
                ToastChromeTheme {
                    Surface(Modifier.requiredSize(393.dp,850.dp),color=ToastChrome.Background) {
                        Column(content=body)
                    }
                }
            }
        }
    }
    @Composable private fun ColumnScope.BrowserFixture(state:ThemeEditorState,message:String="Order 4827") {
        Box(Modifier.weight(1f)) {ThemeBrowserScreen(owner,state,message,false,{},{},{})}
    }
    @Composable private fun ReferenceThumbnail(tag:String,sign:SignSnapshot) {
        HistoryThemeThumbnail(sign,Modifier.size(64.dp,36.dp).testTag(tag)
            .clip(RoundedCornerShape(4.dp)).border(1.dp,ToastChrome.Outline,RoundedCornerShape(4.dp)))
    }
    private fun pixels(tag:String,row:Boolean=false):IntArray {
        val bounds=compose.onNodeWithTag(tag,useUnmergedTree=true).fetchSemanticsNode().boundsInRoot
        lateinit var result:IntArray
        compose.runOnIdle {
            val root=view.rootView
            val bitmap=Bitmap.createBitmap(root.width,root.height,Bitmap.Config.ARGB_8888)
            root.draw(Canvas(bitmap))
            result=IntArray(60*32)
            bitmap.getPixels(result,0,60,(bounds.left+2).toInt(),
                (if(row) bounds.center.y-16 else bounds.top+2).toInt(),60,32)
            bitmap.recycle()
        }
        return result
    }
    private fun row(id:String)=pixels("theme-tile-$id",row=true)

    @Test fun built_in_rows_render_their_own_names_instead_of_the_editor_message() {
        val classic=ThemeCatalog.presets.first {it.id=="classic-white-on-black"}
        val white=ThemeCatalog.presets.first {it.id=="black-on-white"}
        content {
            BrowserFixture(ThemeEditorState(loading=false))
            Row {
                ReferenceThumbnail("classic-name",SignSnapshot("Classic",classic.snapshot))
                ReferenceThumbnail("white-name",SignSnapshot("Black on White",white.snapshot))
            }
        }
        assertArrayEquals("Classic must paint its own compact name",pixels("classic-name"),row(classic.id))
        assertArrayEquals("Other built-ins must paint their own names",pixels("white-name"),row(white.id))
    }

    @Test fun identical_custom_appearances_paint_distinct_names_and_rename_invalidates_cached_text() {
        val original=PersonalTheme("first","Morning",ThemeCatalog.classic,1,1)
        val second=original.copy(id="second",name="Evening")
        var first by mutableStateOf(original)
        content {
            BrowserFixture(ThemeEditorState(personalThemes=listOf(first,second),loading=false))
            Row {
                ReferenceThumbnail("first-name",SignSnapshot(first.name,first.snapshot))
                ReferenceThumbnail("second-name",SignSnapshot(second.name,second.snapshot))
            }
        }
        val before=row(first.id)
        assertArrayEquals(pixels("first-name"),before)
        assertArrayEquals(pixels("second-name"),row(second.id))
        assertFalse("Names differ even when theme recipes are identical",before.contentEquals(row(second.id)))
        compose.runOnIdle {first=first.copy(name="Evening",updatedAt=2)}
        assertArrayEquals("Renaming must replace cached text for the same ID and recipe",pixels("first-name"),row(first.id))
        assertArrayEquals("Equal names and recipes must now look the same",row(second.id),row(first.id))
        assertFalse(before.contentEquals(row(first.id)))
        compose.onAllNodesWithText("Evening").assertCountEquals(2)
        assertEquals(original.snapshot,first.snapshot)
    }

    @Test fun long_custom_name_uses_safe_name_preview_without_changing_its_full_row_label() {
        val name="A long personal name ".repeat(20)
        val personal=PersonalTheme("long-name",name,ThemeCatalog.classic,1,1)
        // ASCII name exceeds sign limits: retain 239 complete graphemes plus the ellipsis.
        val preview=name.take(239)+"…"
        content {
            BrowserFixture(ThemeEditorState(personalThemes=listOf(personal),loading=false))
            ReferenceThumbnail("long-name-reference",SignSnapshot(preview,personal.snapshot))
        }
        assertArrayEquals(pixels("long-name-reference"),row(personal.id))
        assertTrue("The preview must still paint name text",row(personal.id).any {(it and 0x00FFFFFF)!=0})
        compose.onNodeWithText(name).assertTextEquals(name)
        assertEquals(name,personal.name)
    }

    @Test fun theme_recipe_changes_refresh_the_name_thumbnail_while_preserving_its_name() {
        var personal by mutableStateOf(PersonalTheme("color","Evening",ThemeCatalog.classic,1,1))
        content {
            BrowserFixture(ThemeEditorState(personalThemes=listOf(personal),loading=false))
            ReferenceThumbnail("name-reference",SignSnapshot(personal.name,personal.snapshot))
        }
        assertArrayEquals(pixels("name-reference"),row(personal.id))
        val before=row(personal.id)
        compose.runOnIdle {personal=personal.copy(snapshot=personal.snapshot.copy(textColor=0xFFFFBB55),updatedAt=2)}
        assertArrayEquals(pixels("name-reference"),row(personal.id))
        assertFalse("Appearance edits must invalidate thumbnail layout/draw caches",before.contentEquals(row(personal.id)))
        assertEquals("Evening",personal.name)
    }
}

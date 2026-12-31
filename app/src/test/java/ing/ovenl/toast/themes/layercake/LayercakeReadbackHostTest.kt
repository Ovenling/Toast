package ing.ovenl.toast.themes.layercake

import java.nio.ByteBuffer
import org.junit.Assert.assertArrayEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30, 36])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LayercakeReadbackHostTest {
    @Test fun readbackFlipsRowsAndPreservesChannelsAndAlpha() {
        val rgba = ByteBuffer.allocateDirect(16).put(byteArrayOf(
            1, 2, 3, -1, -1, 0, 0, -128,
            4, 5, 6, -1, 0, -1, 0, -1,
        ))
        val bitmap = layercakeReadbackBitmap(rgba, 2, 2)
        val actual = IntArray(4)
        bitmap.getPixels(actual, 0, 2, 0, 0, 2, 2)
        assertArrayEquals(intArrayOf(
            0xff040506.toInt(), 0xff00ff00.toInt(),
            0xff010203.toInt(), 0x80ff0000.toInt(),
        ), actual)
    }
}

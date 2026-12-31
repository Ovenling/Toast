"""Thread-boundary guards complement host lifecycle tests; these do not execute EGL."""
from pathlib import Path
import unittest
ROOT = Path(__file__).resolve().parents[2]
BASE = ROOT / 'app/src/main/java/ing/ovenl/toast/themes/layercake'

class GpuNavigationNonblockingTest(unittest.TestCase):
    def test_ui_teardown_never_copies_gpu_pixels_synchronously(self):
        views = (BASE / 'LayercakeGpuViews.kt').read_text()
        self.assertNotIn('getBitmap(', views, 'TextureView GPU copy can wait on RenderThread during navigation')
        self.assertNotIn('glReadPixels(', views)
        self.assertIn('LayercakeGpuRuntime.retainWindowFrame(', views)

    def test_worker_capture_keeps_context_alive_until_retained_frame_finishes(self):
        runtime = (BASE / 'LayercakeGpuRuntime.kt').read_text()
        self.assertIn('private val captures = LayercakeGpuCaptures()', runtime)
        self.assertIn('!captures.pending', runtime)
        self.assertIn('window.lastFrame.set(frame)', runtime)
        self.assertIn('renderSnapshot(state, frame)', runtime)
        self.assertIn('Trace.beginSection(', runtime)

if __name__ == '__main__': unittest.main()

"""Real-driver temporal regression: line motion must not pulse in brightness."""
import importlib.util
from pathlib import Path
import unittest
import numpy as np

SCRIPT = Path(__file__).resolve().parents[1] / 'verify-synthwave-temporal.py'
spec = importlib.util.spec_from_file_location('synthwave_temporal', SCRIPT)
temporal = importlib.util.module_from_spec(spec)
spec.loader.exec_module(temporal)


class SynthwaveTemporalTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.mesa = temporal.GPU.Mesa()

    @classmethod
    def tearDownClass(cls):
        cls.mesa.close()

    def test_moving_cross_lines_preserve_energy_at_pixel_and_horizon_boundaries(self):
        # Reverting the runtime cross-line filter to the original smoothstep must
        # fail: the original pulses by 12-45%, despite an unchanged nominal width.
        for width, height in ((320, 180), (360, 640), (1280, 720)):
            for footprint in (0.06, 0.15, 0.20):
                with self.subTest(width=width, height=height, footprint=footprint):
                    result = temporal.line_energy_sweep(
                        self.mesa, temporal.ASSET.read_text(), width, height,
                        footprint, speed=0.45)
                    self.assertGreaterEqual(result['normalized_energy_mean'], 1.04,
                                            'Hiding the cross-lines is not a flicker fix')
                    self.assertLessEqual(result['normalized_energy_mean'], 1.16,
                                         'Preserve the original 1.1-pixel line weight')
                    self.assertLessEqual(result['relative_energy_range'], 0.04,
                                         'Moving cross-line brightness must stay within 4%')
                    self.assertLessEqual(result['relative_contrast_energy_range'], 0.06,
                        'Conserved brightness alone must not hide contrast shimmer at pixel boundaries')

    def test_retained_thumbnail_filters_the_raster_footprint_at_logical_resolution(self):
        # The retained-preview bridge renders at 384x216 with 1920x1080 logical
        # uniforms. A filter based only on u_resolution samples five-pixel gaps
        # and loses/pulses thin cross-lines rather than reconstructing them.
        for footprint in (0.06, 0.15, 0.20):
            with self.subTest(footprint=footprint):
                result = temporal.line_energy_sweep(
                    self.mesa, temporal.ASSET.read_text(), 1920, 1080,
                    footprint, speed=0.45, raster_height=216)
                self.assertAlmostEqual(result['normalized_energy_mean'], 0.22, delta=0.012)
                self.assertLessEqual(result['relative_energy_range'], 0.04)
                self.assertLessEqual(result['relative_contrast_energy_range'], 0.06)

    def test_previous_filter_reproduces_the_residual_shimmer(self):
        baseline = temporal.line_energy_sweep(
            self.mesa, temporal.BASELINE.read_text(), 1280, 720, 0.15, 0.45)
        self.assertLess(baseline['relative_energy_range'], 0.01)
        self.assertGreater(baseline['relative_contrast_energy_range'], 0.50)
        self.assertFalse(baseline['passed'])

    def test_complete_grid_is_smoother_without_hiding_lines_or_changing_the_sky(self):
        # Actual final production RGB, including static perspective lines, max
        # composition, broad glow and clipping. Replacing only the isolated test
        # output cannot satisfy this independent complete-frame regression.
        self.mesa.current('gles')
        programs = [self.mesa.compile(path.read_text(), path.name)[0]
                    for path in (temporal.BASELINE, temporal.ASSET)]
        try:
            for width, height in ((320, 180), (640, 360), (360, 640), (1280, 720)):
                with self.subTest(width=width, height=height):
                    far = int(height * (temporal.DEFAULTS['horizon'] + (1.1 / (height * 0.20)) ** 0.5))
                    near = int(height * (temporal.DEFAULTS['horizon'] + (1.1 / (height * 0.08)) ** 0.5))
                    profiles = [[], []]
                    for frame in range(31):
                        images = [self.mesa.render(program, width, height,
                            temporal.values(width, height, frame / 30.0, 2.0))
                            for program in programs]
                        sky = int(height * temporal.DEFAULTS['horizon']) - 2
                        np.testing.assert_array_equal(images[0][:sky], images[1][:sky])
                        for target, pixels in enumerate(images):
                            profiles[target].append(pixels[far:near, :, :3].astype(float).mean(axis=1) / 255.0)
                    before, after = map(temporal.temporal_curvature, profiles)
                    self.assertLess(after, before * 0.60,
                        'Whole-grid row contrast must have at least 40% less abrupt frame-to-frame change')
                    self.assertGreater(np.mean(profiles[1]), np.mean(profiles[0]) * 0.85,
                        'Dimming away the distant grid is not a valid improvement')
        finally:
            for program in programs:
                self.mesa.glDeleteProgram(program)


if __name__ == '__main__':
    unittest.main()

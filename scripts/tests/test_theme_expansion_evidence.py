"""Unit tests for the artifact-only contact-sheet packager."""
import importlib.util
import tempfile
import unittest
from pathlib import Path
from PIL import Image

SCRIPT = Path(__file__).resolve().parents[1] / 'make-theme-expansion-evidence.py'


class ExpansionEvidenceTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        spec = importlib.util.spec_from_file_location('theme_expansion_evidence', SCRIPT)
        cls.module = importlib.util.module_from_spec(spec)
        spec.loader.exec_module(cls.module)

    def test_manifest_rejects_incomplete_matrix(self):
        with self.assertRaisesRegex(ValueError, '224'):
            self.module.validate_manifest([])

    def test_contact_sheet_pastes_actual_frame_pixels(self):
        with tempfile.TemporaryDirectory() as temporary:
            root = Path(temporary)
            Image.new('RGB', (480, 270), (12, 34, 56)).save(root / 'source.png')
            rows = [{'id': 'example', 'name': 'Example', 'family': 'Essentials',
                     'orientation': 'landscape', 'file': 'source.png'}]
            target = root / 'sheet.png'
            self.module.contact_sheet(rows, root, target, 'Verified frames', columns=1)
            with Image.open(target) as sheet:
                self.assertEqual(sheet.getpixel((20, 100)), (12, 34, 56))

    def test_pixel_stats_detect_motion_and_transparency(self):
        with tempfile.TemporaryDirectory() as temporary:
            root = Path(temporary)
            start = Image.new('RGBA', (2, 2), (20, 30, 40, 255))
            later = start.copy()
            later.putpixel((1, 1), (21, 30, 40, 0))
            start.save(root / 'start.png')
            later.save(root / 'later.png')
            stats = self.module.pixel_stats(root / 'start.png', root / 'later.png')
            self.assertEqual(stats['changed_pixels'], 1)
            self.assertEqual(stats['opaque_pixels_t0'], 4)
            self.assertEqual(stats['opaque_pixels_t5'], 3)


if __name__ == '__main__':
    unittest.main()

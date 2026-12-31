"""Check supplied artwork, Android resource routing and generated launcher masks."""
from pathlib import Path
import hashlib, math, unittest, xml.etree.ElementTree as ET
from PIL import Image, ImageChops
ROOT = Path(__file__).resolve().parents[2]
RES = ROOT / 'app/src/main/res'
ANDROID = '{http://schemas.android.com/apk/res/android}'
DENSITIES = {'mdpi': 1, 'hdpi': 1.5, 'xhdpi': 2, 'xxhdpi': 3, 'xxxhdpi': 4}
SOURCE = ROOT / 'docs/design/icon/toast-icon-source.png'

class LauncherIconTest(unittest.TestCase):
    def test_original_user_art_is_retained_byte_for_byte(self):
        self.assertEqual(hashlib.sha256(SOURCE.read_bytes()).hexdigest(), '0a394e9778870e2246b75e63736e36469a5edeeffa80e6c6f49577346c9b7276')
        with Image.open(SOURCE) as im: self.assertEqual(im.size, (512, 512))

    def test_manifest_selects_normal_and_round_launcher_resources(self):
        app = ET.parse(ROOT/'app/src/main/AndroidManifest.xml').getroot().find('application')
        self.assertEqual(app.get(ANDROID+'icon'), '@mipmap/ic_launcher')
        self.assertEqual(app.get(ANDROID+'roundIcon'), '@mipmap/ic_launcher_round')

    def test_adaptive_routing_includes_original_background_and_new_art(self):
        for version in (26, 33):
            for name in ('ic_launcher', 'ic_launcher_round'):
                with self.subTest(version=version, name=name):
                    path = RES/f'mipmap-anydpi-v{version}/{name}.xml'
                    self.assertTrue(path.is_file(), f'Missing adaptive resource {path}')
                    xml = ET.parse(path).getroot()
                    self.assertEqual(xml.tag, 'adaptive-icon')
                    self.assertEqual(xml.find('background').get(ANDROID+'drawable'), '@color/ic_launcher_background')
                    self.assertEqual(xml.find('foreground').get(ANDROID+'drawable'), '@mipmap/ic_launcher_foreground')
                    if version == 33:
                        self.assertEqual(xml.find('monochrome').get(ANDROID+'drawable'), '@mipmap/ic_launcher_monochrome')

    def test_all_launcher_densities_exist_at_android_sizes(self):
        for density, scale in DENSITIES.items():
            for name, dp in (('ic_launcher',48),('ic_launcher_round',48),('ic_launcher_foreground',108),('ic_launcher_monochrome',108)):
                with self.subTest(density=density,name=name):
                    p=RES/f'mipmap-{density}/{name}.png'
                    self.assertTrue(p.is_file(),f'Missing density asset {p}')
                    with Image.open(p) as im: self.assertEqual(im.size,(int(dp*scale),)*2)

    def test_regular_icons_are_only_density_resizes_of_original(self):
        # Lanczos conversion has a small implementation-dependent edge rounding tolerance.
        with Image.open(SOURCE) as original:
            for density,scale in DENSITIES.items():
                p=RES/f'mipmap-{density}/ic_launcher.png'
                self.assertTrue(p.is_file(),f'Missing source-art resize {p}')
                with Image.open(p).convert('RGBA') as actual:
                    expected=original.resize(actual.size,Image.Resampling.LANCZOS)
                    self.assertLess(sum(ImageChops.difference(expected,actual).convert('RGB').resize((1,1)).getpixel((0,0))),10)
                    self.assertEqual(actual.getpixel((int(actual.width*285/512),int(actual.height*210/512))),(255,195,75,255))

    def test_adaptive_mark_fits_the_guaranteed_safe_circle(self):
        p=RES/'mipmap-xxxhdpi/ic_launcher_foreground.png'
        self.assertTrue(p.is_file(),'New adaptive foreground is missing')
        with Image.open(p).convert('RGBA') as im:
            mark=[]
            for y in range(im.height):
                for x in range(im.width):
                    r,g,b,a=im.getpixel((x,y))
                    if a>128 and r>100: mark.append((x,y))
            self.assertGreater(len(mark),1000)
            max_radius=max(math.hypot(x+.5-im.width/2,y+.5-im.height/2) for x,y in mark)/4
            self.assertLessEqual(max_radius,33,'Toast artwork clips an Android guaranteed-safe mask')
            self.assertGreater(max(x for x,y in mark)-min(x for x,y in mark),48*4)

    def test_themed_icon_has_toast_outline_butter_and_transparent_center(self):
        p=RES/'mipmap-xxxhdpi/ic_launcher_monochrome.png'
        self.assertTrue(p.is_file(),'Matching themed mask is missing')
        with Image.open(p).convert('RGBA') as im:
            # Coordinates are original source mapped to the central 72 of 108 dp.
            def alpha(x,y): return im.getpixel((int(72+x/512*288),int(72+y/512*288)))[3]
            self.assertEqual(alpha(256,85),255)  # crust
            self.assertEqual(alpha(285,210),255) # butter
            self.assertEqual(alpha(256,350),0)   # bread interior
            self.assertEqual(alpha(40,256),0)    # background
            self.assertEqual(im.getpixel((0,0))[3],0)

    def test_old_placeholder_resources_are_removed(self):
        for p in ('drawable/ic_launcher_foreground.xml','drawable/ic_launcher_monochrome.xml','mipmap-anydpi/ic_launcher.xml'):
            self.assertFalse((RES/p).exists(),f'Obsolete T placeholder remains: {p}')

if __name__=='__main__': unittest.main()

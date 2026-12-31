"""Regression guard for the release build contract; APK checks verify the outcome."""
from pathlib import Path
import re
import unittest

ROOT = Path(__file__).resolve().parents[2]


class ReleaseConfigurationTest(unittest.TestCase):
    def setUp(self):
        self.build = (ROOT / "app/build.gradle.kts").read_text()

    def test_release_enables_optimization_and_disables_debugging(self):
        release = re.search(r'getByName\("release"\)\s*\{(.*?)\n        \}', self.build, re.S)
        self.assertIsNotNone(release, "Explicit release build type is required")
        for assignment in ("isDebuggable = false", "isMinifyEnabled = true", "isShrinkResources = true"):
            self.assertIn(assignment, release.group(1))
        self.assertIn('getDefaultProguardFile("proguard-android-optimize.txt")', release.group(1))
        self.assertIn('"proguard-rules.pro"', release.group(1))

    def test_release_preserves_application_identity(self):
        self.assertIn('applicationId = "ing.ovenl.toast"', self.build)
        self.assertIn('namespace = "ing.ovenl.toast"', self.build)
        self.assertNotIn("applicationIdSuffix", self.build)
        self.assertIn("minSdk = 30", self.build)
        code = int(re.search(r"versionCode = (\d+)", self.build).group(1))
        self.assertGreaterEqual(code, 1)
        self.assertLessEqual(code, 2_100_000_000)
        self.assertRegex(self.build, r'versionName = "\d+\.\d+\.\d+"')

    def test_release_rules_do_not_disable_or_blanket_suppress_optimization(self):
        path = ROOT / "app/proguard-rules.pro"
        self.assertTrue(path.is_file(), "App release rule audit is required")
        rules = "\n".join(line for line in path.read_text().splitlines() if not line.lstrip().startswith("#"))
        for unsafe in ("-dontobfuscate", "-dontoptimize", "-dontshrink", "-ignorewarnings", "-dontwarn **", "-keep class ing.ovenl.toast.**"):
            self.assertNotIn(unsafe, rules)


if __name__ == "__main__":
    unittest.main()

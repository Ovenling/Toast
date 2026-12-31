"""Provenance and mechanical-translation contracts for the Layercake port."""
import hashlib
import importlib.util
import json
from pathlib import Path
import re
import subprocess
import sys
import tempfile
import unittest

ROOT = Path(__file__).resolve().parents[2]
SOURCE = ROOT / 'docs/layercake-source'
ASSETS = ROOT / 'app/src/main/assets/layercake'
TRANSLATOR = ROOT / 'scripts/generate-layercake-shaders.py'
KOTLIN = ROOT / 'app/src/main/java/ing/ovenl/toast/themes/layercake/LayercakeShaders.kt'
IDS = {
    'ink_weather', 'aurora', 'velvet_light', 'silk_current', 'dune_light',
    'prism_drift', 'eclipse_halo', 'chromatic_weave', 'paper_fold',
    'porcelain_pulse', 'topographic_drift', 'lava_lagoon', 'orbiting_arcs',
    'pentagon_tunnel', 'swirly_tunnel', 'synthwave',
}


def load_translator(test):
    test.assertTrue(TRANSLATOR.is_file(), 'The deterministic shader translator must exist')
    spec = importlib.util.spec_from_file_location('layercake_translate', TRANSLATOR)
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


class LayercakeSourceTests(unittest.TestCase):
    def test_complete_original_inventory(self):
        self.assertEqual(IDS, {p.stem for p in SOURCE.glob('*.frag')})
        for name in ('background_noise.glsl', 'builtin_quad.vert', 'defaults.json', 'manifest.json'):
            self.assertTrue((SOURCE / name).is_file(), name)

    def test_original_bytes_match_independently_supplied_sha256(self):
        self.assertTrue((SOURCE / 'manifest.json').is_file(), 'Original SHA-256 manifest must exist')
        manifest = json.loads((SOURCE / 'manifest.json').read_text())
        self.assertEqual({f'{name}.frag' for name in IDS} | {'background_noise.glsl', 'builtin_quad.vert'}, set(manifest['files']))
        for name, expected in manifest['files'].items():
            data = (SOURCE / name).read_bytes()
            with self.subTest(name=name):
                self.assertEqual(len(data), expected['bytes'])
                self.assertEqual(hashlib.sha256(data).hexdigest(), expected['sha256'])
                self.assertEqual('original-file-sha256', expected['verification'])

    def test_original_defaults_cover_exact_uniform_interface(self):
        module = load_translator(self)
        defaults = json.loads((SOURCE / 'defaults.json').read_text())
        self.assertEqual(IDS, set(defaults))
        builtins = {'qt_Matrix', 'qt_Opacity', 'layercake_time', 'layercake_resolution'}
        for name in sorted(IDS):
            fields = module.parse_uniforms((SOURCE / f'{name}.frag').read_text())
            params = {key: type_name for type_name, key in fields if key not in builtins}
            with self.subTest(name=name):
                self.assertEqual(set(defaults[name]), set(params))
                for key, value in defaults[name].items():
                    self.assertEqual('vec3' if isinstance(value, list) else 'float', params[key])
                    if isinstance(value, list):
                        self.assertEqual(3, len(value))


class LayercakeTranslationTests(unittest.TestCase):
    def test_aurora_keeps_its_original_resolution_free_interface(self):
        module = load_translator(self)
        source = (SOURCE / "aurora.frag").read_text()
        self.assertNotIn("layercake_resolution", dict((name, kind) for kind, name in module.parse_uniforms(source)))
        self.assertNotIn("u_layercake_resolution", module.translate_fragment(source, ""))

    def test_translation_changes_only_glsl_interface_and_namespace(self):
        module = load_translator(self)
        noise = (SOURCE / 'background_noise.glsl').read_text()
        for name in sorted(IDS):
            original = (SOURCE / f'{name}.frag').read_text()
            translated = module.translate_fragment(original, noise)
            fields = module.parse_uniforms(original)
            with self.subTest(name=name):
                self.assertTrue(translated.startswith('#version 300 es\nprecision highp float;\nprecision highp int;\n'))
                self.assertNotIn('ubuf.', translated)
                self.assertNotIn('#include', translated)
                self.assertNotIn('layout(std140', translated)
                self.assertIn('in vec2 v_uv;', translated)
                self.assertIn('layout(location = 0) out vec4 fragColor;', translated)
                self.assertEqual(fields, re.findall(r'^uniform (\w+) u_(\w+);$', translated, re.M))
                original_body = original.split('} ubuf;', 1)[1]
                translated_body = translated.split('// Original mathematical body follows.\n', 1)[1]
                self.assertEqual(original_body.replace('ubuf.', 'u_'), translated_body)
                if '#include "background_noise.glsl"' in original:
                    self.assertIn(noise, translated)

    def test_runtime_filter_changes_only_synthwave_cross_lines(self):
        module = load_translator(self)
        noise = (SOURCE / 'background_noise.glsl').read_text()
        for name in sorted(IDS):
            translated = module.translate_fragment((SOURCE / f'{name}.frag').read_text(), noise)
            runtime = module.apply_runtime_fixes(name, translated)
            with self.subTest(name=name):
                if name != 'synthwave':
                    self.assertEqual(translated, runtime)
                else:
                    self.assertIn('float horizontalGridLine(', runtime)
                    self.assertIn('float vertical = gridLine(x * scale * 4.0, width);', runtime)
                    self.assertNotIn('gridLine(z * scale * 2.0 + t,', runtime)
                    self.assertEqual(2, runtime.count('horizontalGridLine(below, scale, t,'))
        with self.assertRaises(ValueError):
            module.apply_runtime_fixes('synthwave', 'unexpected shader body')

    def test_refuses_unknown_includes_or_unparsed_uniforms(self):
        module = load_translator(self)
        fixture = (SOURCE / 'aurora.frag').read_text()
        with self.assertRaises(ValueError):
            module.translate_fragment(fixture.replace('#version 440', '#version 440\n#include "unknown.glsl"'), '')
        with self.assertRaises(ValueError):
            module.translate_fragment(fixture.replace('float speed;', 'float speed[2];'), '')

    def test_checked_in_assets_and_helper_are_current_and_deterministic(self):
        module = load_translator(self)
        self.assertTrue(KOTLIN.is_file(), 'The Android asset helper must exist')
        with tempfile.TemporaryDirectory() as directory:
            generated = Path(directory) / 'assets'
            helper = Path(directory) / 'LayercakeShaders.kt'
            module.generate_assets(SOURCE, generated, helper)
            self.assertEqual({f'{name}.frag' for name in IDS} | {'defaults.json', 'uniforms.json'}, {p.name for p in generated.iterdir()})
            for expected in generated.iterdir():
                actual = ASSETS / expected.name
                self.assertTrue(actual.is_file(), str(actual))
                self.assertEqual(expected.read_bytes(), actual.read_bytes(), expected.name)
            self.assertEqual(helper.read_bytes(), KOTLIN.read_bytes())
            before = {p.name: p.read_bytes() for p in generated.iterdir()}
            module.generate_assets(SOURCE, generated, helper)
            self.assertEqual(before, {p.name: p.read_bytes() for p in generated.iterdir()})
        result = subprocess.run([sys.executable, str(TRANSLATOR), '--check'], capture_output=True, text=True)
        self.assertEqual(0, result.returncode, result.stdout + result.stderr)

    def test_helper_embeds_the_same_unquantized_defaults_and_rejects_unknown_ids(self):
        self.assertTrue(KOTLIN.is_file(), 'The Android asset helper must exist')
        helper = KOTLIN.read_text()
        embedded = re.search(r'private const val DEFAULTS_JSON = """(.*?)"""', helper, re.S)
        self.assertIsNotNone(embedded)
        self.assertEqual(json.loads((SOURCE / 'defaults.json').read_text()), json.loads(embedded.group(1)))
        self.assertIn('fun fragment(context: Context, id: String): String', helper)
        self.assertIn('fun uniforms(id: String): Map<String, FloatArray>', helper)
        self.assertIn('require(id in defaults)', helper)
        self.assertIn('name to', helper)
        self.assertNotIn('toInt()', helper)


if __name__ == '__main__':
    unittest.main()

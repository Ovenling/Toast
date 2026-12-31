# Layercake source provenance

This directory preserves the original GLSL source for Toast's Layercake backgrounds. These files are reference/provenance inputs, not the Android runtime assets. Do not change their shader mathematics or reformat them: `manifest.json` records independently reported original-file SHA-256 hashes and byte counts.

## Origin

The source set is based on Layercake commit
`a1c129c6d82f95289b8973abf3ca6fd433992139` plus six local shaders
absent from that revision. Use the bundled `topographic_drift`,
`lava_lagoon`, `orbiting_arcs`, `pentagon_tunnel`, `swirly_tunnel` and
`synthwave` sources to reproduce the complete set. Verify the files
against `manifest.json`. The source snapshot had no project-wide or
shader-specific license. Third-party asset licenses do not cover these shaders.

- Original shaders: `src/shaders/*.frag`
- Shared integer-hash noise: `src/shaders/background_noise.glsl`
- Original Qt quad vertex stage: `src/shaders/builtin_quad.vert`
- Exact parameter defaults: `src/lua/scene_api.h`, current `Layercake.bg` catalogue
- Native resource mapping: `src/lua/composition.cpp`
- Native uniform/clock delivery: `src/render/qsb_shader_item.cpp`

`defaults.json` preserves all 16 catalogue entries and their numeric RGB values. It is structured catalogue data, not an original-file byte copy. The shader originals retain their original LF line endings and final LF.

## Reproduction

From the Toast root:

```
python3 scripts/generate-layercake-shaders.py
python3 scripts/generate-layercake-shaders.py --check
python3 -m unittest discover -s scripts/tests -p 'test_layercake_shaders.py' -v
```

The generator verifies every original checksum before producing `app/src/main/assets/layercake/` and `LayercakeShaders.kt`. Its only mathematical-body transformation is the uniform namespace replacement `ubuf.FIELD` → `u_FIELD`. It replaces GLSL 440's Qt uniform block with ES300 named uniforms, supplies high-precision float/integer defaults, removes the unsupported fragment-input location qualifier, and expands the exact shared noise source. It does not approximate, animate a rendered bitmap, quantize the original colors, or substitute a generic procedural effect.

`uniforms.json` preserves original field order, type, generated uniform name, and runtime/default ownership. The Android helper returns original unprefixed parameter names and fresh float arrays; the renderer supplies `u_layercake_time`, `u_layercake_resolution` when present, and `u_qt_Opacity`. The original fragment matrix declaration is preserved as an unused named uniform. Aurora never had a resolution uniform.

## Rendering contract

- The normalized UV origin is at the upper left, with y increasing downward. Ink Weather performs its own explicit y flip.
- The source clock is absolute elapsed seconds. Most effects use `time * speed + time_offset`; Velvet Light uses `(time + time_offset) * speed`; Aurora uses `time * speed` without offset or seed.
- Preserve source aspect-ratio and derivative calculations. Most radial dimensions use canvas-height units.
- Shared grain is deterministic integer-hash noise, including float-bit seed encoding. Ink Weather instead varies its grain with `floor(t * 60)`.
- Opaque source color is premultiplied by node opacity. No texture, network, audio, or simulation input is required.

The Python tests prove source integrity and deterministic translation. Kotlin host tests prove asset/default delivery only. Neither is a claim of physical Android GPU execution; native desktop-GL versus GLES shader parity and physical-device behavior need their own evidence.

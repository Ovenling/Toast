#!/usr/bin/env python3
"""Actual Mesa GLES temporal regression evidence for Synthwave's cross-lines.

Follow an isolated production line kernel across four pixel rows, measuring both
integrated brightness and squared contrast. A box filter can preserve the former
while pulsing the latter by over 50%. Diagnostic values are packed into two RGBA8
channels to avoid amplifying readback rounding after dividing out horizon fade.
Ordinary full-scene sequences separately exercise unmodified RGBA8 production
output, including index selection, perspective intersections, and glow.
"""
from __future__ import annotations
import argparse
import hashlib
import importlib.util
import json
from pathlib import Path
from datetime import datetime, timezone
import numpy as np
from PIL import Image, ImageDraw

ROOT = Path(__file__).resolve().parents[1]
SOURCE = ROOT / 'docs/layercake-source'
ASSET = ROOT / 'app/src/main/assets/layercake/synthwave.frag'
OUTPUT = ROOT / 'app/build/verification/synthwave-grid'
BASELINE = ROOT / 'scripts/tests/fixtures/synthwave-v1.frag'
RAW_OUTPUT = OUTPUT / 'frames'


def load_script(name, path):
    spec = importlib.util.spec_from_file_location(name, path)
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


GPU = load_script('layercake_gpu', ROOT / 'scripts/verify-layercake-gpu.py')
TRANSLATOR = load_script('layercake_translator', ROOT / 'scripts/generate-layercake-shaders.py')
DEFAULTS = json.loads((SOURCE / 'defaults.json').read_text())['synthwave']


def original_asset():
    return TRANSLATOR.translate_fragment((SOURCE / 'synthwave.frag').read_text(),
                                         (SOURCE / 'background_noise.glsl').read_text())


def diagnostic_shader(shader, line_index=None):
    output = 'fragColor = vec4(clamp(color, 0.0, 1.0), 1.0) * u_qt_Opacity;'
    if shader.count(output) != 1:
        raise ValueError('Synthwave output changed; revalidate temporal diagnostic')
    expression = 'horizontal'
    if line_index is not None and 'float horizontalGridCoverage(' in shader:
        # Isolate one real production line kernel, so adjacent line tails cannot
        # contaminate its conserved-energy measurement. Full-scene sequences
        # below separately exercise ordinary index selection and composition.
        expression = f'horizontalGridCoverage({line_index:.1f}, below, scale, t, width, res.y)'
    # Pack to two RGBA8 channels so the intentionally dim horizon fade does not
    # amplify 8-bit readback rounding into a false numerical regression. Normal
    # full-scene evidence still uses the unmodified production RGBA8 output.
    encoded = f'''float diagnostic = floor(clamp({expression}, 0.0, 1.0) * 65535.0 + 0.5);
    fragColor = vec4(floor(diagnostic / 256.0) / 255.0, mod(diagnostic, 256.0) / 255.0, 0.0, 1.0);'''
    return shader.replace(output, encoded)


def values(width, height, time, speed):
    return dict(DEFAULTS, layercake_resolution=[float(width), float(height)],
                layercake_time=float(time), speed=float(speed), qt_Opacity=1.0)


def horizon_fade(footprint):
    amount = np.clip((footprint - 0.08) / (0.25 - 0.08), 0.0, 1.0)
    return 1.0 - amount * amount * (3.0 - 2.0 * amount)


def line_energy_sweep(mesa, shader, width, height, footprint, speed, samples=65,
                      raster_height=None):
    """Follow one actual world-grid cross-line across four pixel boundaries.

    The oracle uses only the theme's known perspective and visibility contract,
    not the runtime filtering implementation. Different speeds exercise runtime
    time*speed evaluation, and every sample is separately rasterized by Mesa.
    """
    mesa.current('gles')
    scale = DEFAULTS['grid_scale']
    projection = 1.1 * scale
    raster_height = raster_height or height
    expected_energy = DEFAULTS['grid_width'] * min(raster_height / height, 1.0)
    start_below = (projection / (raster_height * footprint)) ** 0.5
    world_line = round(projection / start_below) + 1
    program, _ = mesa.compile(diagnostic_shader(shader, world_line), 'synthwave-temporal-line')
    start_y = raster_height * (DEFAULTS['horizon'] + start_below)
    energies, contrast_energies, times, positions = [], [], [], []
    try:
        for center_y in np.linspace(start_y, start_y + 4.0, samples):
            below = center_y / raster_height - DEFAULTS['horizon']
            phase = world_line - projection / below
            time = (phase - DEFAULTS['time_offset']) / speed
            pixels = mesa.render(program, 4, raster_height, values(width, height, time, speed))
            # Horizontal lines are x-independent; width=4 avoids needless fill.
            low, high = int(center_y) - 3, int(center_y) + 4
            decoded = (pixels[:, :, 0].astype(float) * 256.0 + pixels[:, :, 1]) / 65535.0
            energy = decoded[low:high].mean(axis=1).sum()
            fade = horizon_fade(projection / (raster_height * below * below))
            energies.append(float(energy / fade))
            profile = decoded[low:high].mean(axis=1) / fade
            contrast_energies.append(float(np.sum(profile * profile)))
            times.append(float(time)); positions.append(float(center_y))
    finally:
        mesa.glDeleteProgram(program)
    mean = float(np.mean(energies))
    return {'width': width, 'height': height, 'raster_height': raster_height, 'speed': speed,
            'expected_energy': expected_energy,
            'start_cell_footprint_pixels_inverse': footprint,
            'samples': samples, 'first_time_seconds': times[0],
            'last_time_seconds': times[-1], 'normalized_energy_mean': mean,
            'relative_energy_range': float(np.ptp(energies) / mean) if mean else 1.0,
            'energies': energies, 'row_centers': positions,
            'contrast_energy_mean': float(np.mean(contrast_energies)),
            'relative_contrast_energy_range': float(np.ptp(contrast_energies) / np.mean(contrast_energies)),
            'contrast_energies': contrast_energies,
            'passed': bool(0.95 * expected_energy <= mean <= 1.05 * expected_energy and
                           np.ptp(energies) / mean <= 0.04 and
                           np.ptp(contrast_energies) / np.mean(contrast_energies) <= 0.06)}


def temporal_curvature(profiles):
    """RMS frame-to-frame acceleration of row-averaged real RGB (30 Hz).

    Lower is smoother, but this includes legitimate moving edges; it supplements
    the isolated energy oracle and is not itself an Android flicker guarantee.
    """
    return float(np.sqrt(np.mean(np.diff(np.asarray(profiles), n=2, axis=0) ** 2)))


def full_scene_sequences(mesa, output, baseline):
    """Render the complete production shader, including glow, at real 30 Hz."""
    mesa.current('gles')
    old_program, _ = mesa.compile(baseline, 'synthwave-previous-runtime-full-scene')
    new_program, _ = mesa.compile(ASSET.read_text(), 'synthwave-runtime-full-scene')
    results = []
    try:
        for width, height in [(320, 180), (640, 360), (360, 640), (1280, 720)]:
            for speed in (0.15, 0.45, 2.0):
                label = f'{width}x{height}-speed{speed}'
                directory = output / 'frames' / label
                directory.mkdir(parents=True, exist_ok=True)
                frames, differences, sky_errors = [], [], []
                far_profiles = [[], []]
                near_profiles = [[], []]
                for frame in range(91):
                    uniforms = values(width, height, frame / 30.0, speed)
                    before = mesa.render(old_program, width, height, uniforms)
                    after = mesa.render(new_program, width, height, uniforms)
                    if frame in (0, 1, 15, 30, 60, 90):
                        Image.fromarray(before).save(directory / f'{frame:02d}-before.png')
                        Image.fromarray(after).save(directory / f'{frame:02d}-after.png')
                    differences.append(GPU.compare(before, after))
                    # Far region is chosen from world-cell footprints, rather
                    # than hand-picking rows that flatter the new filter.
                    near_y = int(height * (DEFAULTS['horizon'] + (1.1 / (height * 0.08)) ** 0.5))
                    far_y = int(height * (DEFAULTS['horizon'] + (1.1 / (height * 0.20)) ** 0.5))
                    for target, rendered in enumerate((before, after)):
                        rgb = rendered[:, :, :3].astype(float) / 255.0
                        far_profiles[target].append(rgb[far_y:near_y].mean(axis=1))
                        near_profiles[target].append(rgb[min(near_y, height - 1):].mean(axis=1))
                    sky_end = int(height * DEFAULTS['horizon']) - 2
                    sky_errors.append(GPU.compare(before[:sky_end], after[:sky_end])['max_channel_error'])
                    # Lossless animated WebP keeps rendered pixels unchanged.
                    paired = Image.new('RGB', (width * 2, height + 24), '#151321')
                    ImageDraw.Draw(paired).text((8, 6),
                        f'Previous box filter | {label} | {frame / 30.0:.3f}s', fill='white')
                    ImageDraw.Draw(paired).text((width + 8, 6),
                        'Normalized low-pass reconstruction', fill='white')
                    paired.paste(Image.fromarray(before).convert('RGB'), (0, 24))
                    paired.paste(Image.fromarray(after).convert('RGB'), (width, 24))
                    frames.append(paired)
                frames[0].save(output / f'{label}-comparison.png')
                frames[0].save(output / f'{label}-comparison.webp', save_all=True,
                               append_images=frames[1:], duration=33, loop=0, lossless=True)
                # Compare adjacent frames: at speed 2 the one-second endpoints
                # coincide after two complete grid cycles, despite real motion.
                after_frames = [np.asarray(Image.open(directory / f'{frame:02d}-after.png'))
                                for frame in (0, 1)]
                motion = GPU.compare(*after_frames)
                results.append({'width': width, 'height': height, 'speed': speed,
                                'frames': 91, 'fps': 30, 'first_time': 0.0, 'last_time': 3.0,
                                'far_temporal_curvature_before': temporal_curvature(far_profiles[0]),
                                'far_temporal_curvature_after': temporal_curvature(far_profiles[1]),
                                'near_mean_brightness_before': float(np.mean(near_profiles[0])),
                                'near_mean_brightness_after': float(np.mean(near_profiles[1])),
                                'sky_max_channel_error': max(sky_errors),
                                'runtime_motion_first_adjacent_frame': motion,
                                'lossless_sequence_sha256': hashlib.sha256(
                                    (output / f'{label}-comparison.webp').read_bytes()).hexdigest(),
                                'original_runtime_differences': differences,
                                'passed': max(sky_errors) == 0 and motion['changed_pixel_percent'] > 0})
                print(f'{label}: 91 full-scene pairs; sky unchanged; actual motion '
                      f'{motion["changed_pixel_percent"]:.2f}% of pixels', flush=True)
    finally:
        mesa.glDeleteProgram(old_program); mesa.glDeleteProgram(new_program)
    return results


def original_parity(mesa):
    """All original sources and all 15 unaffected actual assets retain parity.

    Synthwave's original reference is translated separately; it is deliberately
    not presented as parity of the corrected runtime asset.
    """
    defaults = TRANSLATOR.validate_sources(SOURCE)
    noise = (SOURCE / 'background_noise.glsl').read_text()
    records = []
    for name in sorted(defaults):
        original = (SOURCE / f'{name}.frag').read_text()
        runtime = (GPU.ASSETS / f'{name}.frag').read_text()
        translated = TRANSLATOR.translate_fragment(original, noise)
        reference_only = name == 'synthwave'
        if not reference_only and runtime != translated:
            raise RuntimeError(f'Unrelated runtime shader changed: {name}')
        fields, size = GPU.std140(original)
        mesa.current('desktop')
        desktop, _ = mesa.compile(GPU.expand_desktop(original), name + '-source')
        layout = mesa.verify_layout(desktop, fields, size)
        mesa.current('gles')
        gles, _ = mesa.compile(translated if reference_only else runtime, name + '-parity')
        comparisons = []
        try:
            for width, height in [(320, 180), (256, 256), (180, 320)]:
                for time in (0.0, 1.0, 5.0):
                    uniforms = dict(defaults[name], layercake_time=time, qt_Opacity=1.0,
                        layercake_resolution=[float(width), float(height)],
                        qt_Matrix=[1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1])
                    mesa.current('desktop')
                    before = mesa.render(desktop, width, height, uniforms, fields, size)
                    mesa.current('gles')
                    after = mesa.render(gles, width, height, uniforms)
                    result = GPU.compare(before, after)
                    result.update(width=width, height=height, time=time)
                    result['passed'] = result['max_channel_error'] <= 2 and result['within_1_pixel_percent'] >= 99.9
                    comparisons.append(result)
        finally:
            mesa.current('desktop'); mesa.glDeleteProgram(desktop)
            mesa.current('gles'); mesa.glDeleteProgram(gles)
        records.append({'name': name,
                        'target': 'mechanical original reference only' if reference_only else 'actual runtime asset',
                        'source_sha256': hashlib.sha256(original.encode()).hexdigest(),
                        'runtime_sha256': hashlib.sha256(runtime.encode()).hexdigest(),
                        'original_uniform_layout': layout, 'comparisons': comparisons,
                        'passed': all(item['passed'] for item in comparisons)})
        print(f'{name}: 9 original-parity frames; target={records[-1]["target"]}; '
              f'pass={records[-1]["passed"]}', flush=True)
    return records


def save_evidence(report, output, raw_output):
    """Keep source-distribution evidence small; retain raw framebuffer proof in build/."""
    raw_output.mkdir(parents=True, exist_ok=True)
    (raw_output / 'report.json').write_text(json.dumps(report, indent=2) + '\n')
    compact = json.loads(json.dumps(report))
    compact['context'].pop('extensions', None)
    compact['raw_evidence'] = str(raw_output.relative_to(ROOT)) if raw_output.is_relative_to(ROOT) else str(raw_output)
    for row in compact['sweeps']:
        for key in ('before', 'after'):
            row[key].pop('energies'); row[key].pop('row_centers'); row[key].pop('contrast_energies')
    for row in compact['full_scene_sequences']:
        differences = row.pop('original_runtime_differences')
        row['max_intended_runtime_channel_change'] = max(item['max_channel_error'] for item in differences)
    for row in compact['original_parity']:
        comparisons = row.pop('comparisons')
        row.pop('original_uniform_layout')
        row['uniform_layout_verified_against_driver'] = True
        row['comparisons_count'] = len(comparisons)
        row['max_channel_error'] = max(item['max_channel_error'] for item in comparisons)
        row['byte_exact_comparisons'] = sum(item['max_channel_error'] == 0 for item in comparisons)
        row['minimum_within_1_pixel_percent'] = min(item['within_1_pixel_percent'] for item in comparisons)
    (output / 'report.json').write_text(json.dumps(compact, indent=2) + '\n')
    # These are explicitly labeled compressed previews, not quantitative inputs.
    contact = Image.new('RGB', (960, 564), '#151321')
    draw = ImageDraw.Draw(contact)
    for row, dimensions in enumerate(('640x360', '360x640', '1280x720')):
        source = Image.open(raw_output / f'{dimensions}-speed0.45-comparison.png').convert('RGB')
        source.thumbnail((936, 156))
        draw.text((12, row * 188 + 6), f'{dimensions}, speed 0.45: previous left / corrected right', fill='white')
        contact.paste(source, (12, row * 188 + 26))
    contact.save(output / 'contact-sheet.jpg', quality=85, optimize=True)
    # Native-size cropped horizon detail from the real full-scene sequence.
    # The full original and corrected frames remain in raw_output.
    animation = Image.open(raw_output / '640x360-speed0.45-comparison.webp')
    crops = []
    for frame in range(min(animation.n_frames, 24)):
        animation.seek(frame)
        pair = animation.convert('RGB')
        crop = Image.new('RGB', (320, 24))
        crop.paste(pair.crop((240, 270, 400, 294)), (0, 0))
        crop.paste(pair.crop((880, 270, 1040, 294)), (160, 0))
        crops.append(crop)
    crops[0].save(output / 'horizon-crop.webp', save_all=True,
                  append_images=crops[1:], duration=33, loop=0, lossless=True)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--output', type=Path, default=OUTPUT)
    parser.add_argument('--raw-output', type=Path, default=RAW_OUTPUT)
    parser.add_argument('--baseline', type=Path, default=BASELINE)
    args = parser.parse_args()
    args.output.mkdir(parents=True, exist_ok=True)
    args.raw_output.mkdir(parents=True, exist_ok=True)
    mesa = GPU.Mesa()
    try:
        rows = []
        for width, height in [(320, 180), (640, 360), (360, 640), (1280, 720)]:
            for speed in (0.15, 0.45, 2.0):
                for footprint in (0.06, 0.15, 0.20):
                    before = line_energy_sweep(mesa, args.baseline.read_text(), width, height, footprint, speed)
                    after = line_energy_sweep(mesa, ASSET.read_text(), width, height, footprint, speed)
                    rows.append({'before': before, 'after': after})
                    print(f'{width}x{height} speed={speed} footprint={footprint}: '
                          f'{before["relative_energy_range"]:.3%} -> '
                          f'{after["relative_energy_range"]:.3%}', flush=True)
        reduced = []
        for footprint in (0.06, 0.15, 0.20):
            reduced.append({key: line_energy_sweep(mesa, shader, 1920, 1080, footprint, 0.45,
                            raster_height=216) for key, shader in
                            (('before', args.baseline.read_text()), ('after', ASSET.read_text()))})
        sequences = full_scene_sequences(mesa, args.raw_output, args.baseline.read_text())
        parity = original_parity(mesa)
        report = {'generated_utc': datetime.now(timezone.utc).isoformat(),
                  'context': mesa.details['gles'],
                  'verifier_sha256': hashlib.sha256(Path(__file__).read_bytes()).hexdigest(),
                  'generator_sha256': hashlib.sha256((ROOT / 'scripts/generate-layercake-shaders.py').read_bytes()).hexdigest(),
                  'asset_sha256': hashlib.sha256(ASSET.read_bytes()).hexdigest(),
                  'baseline_sha256': hashlib.sha256(args.baseline.read_bytes()).hexdigest(),
                  'source_sha256': hashlib.sha256((SOURCE / 'synthwave.frag').read_bytes()).hexdigest(),
                  'status': 'PASS' if (all(row['after']['passed'] for row in rows + reduced) and
                                      all(row['passed'] for row in sequences + parity)) else 'FAIL',
                  'sweeps': rows, 'reduced_viewport_sweeps': reduced, 'full_scene_sequences': sequences, 'original_parity': parity,
                  'scope': 'Intentional Synthwave runtime divergence; unchanged original references and 15 other themes.',
                  'limitations': 'Mesa llvmpipe software GLES; no Android device, OEM driver or compositor verification.'}
        save_evidence(report, args.output, args.raw_output)
        return 0 if report['status'] == 'PASS' else 1
    finally:
        mesa.close()


if __name__ == '__main__':
    raise SystemExit(main())

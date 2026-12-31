#!/usr/bin/env python3
"""Independently render Layercake desktop originals and Android GLES assets.

Uses real Mesa EGL/OpenGL execution, never Robolectric. Requires Python 3,
NumPy, Pillow and libEGL.so.1. All fragment programs are compiled by the driver.
Originals keep Qt's std140 UBO; packing is independently calculated, then checked
against the desktop driver's introspected offsets. Only desktop #include lines
are expanded and their unsupported include-extension directive removed.

Run: python scripts/verify-layercake-gpu.py
Artifacts: app/build/verification/layercake/gpu/{report.json,REPORT.md,*.png,frames/}.
This proves software-host fragment parity, not Android device/compositor proof.
"""
from __future__ import annotations
import argparse
import ctypes as C
import hashlib
import json
import os
from pathlib import Path
import re
import struct
import sys
from datetime import datetime, timezone

import numpy as np
from PIL import Image, ImageDraw

ROOT = Path(__file__).resolve().parents[1]
SOURCE = ROOT / 'docs/layercake-source'
ASSETS = ROOT / 'app/src/main/assets/layercake'
OUTPUT = ROOT / 'app/build/verification/layercake/gpu'
RUNTIME = ROOT / 'app/src/main/java/ing/ovenl/toast/themes/layercake/LayercakeGpuRuntime.kt'
I, U, F, V = C.c_int, C.c_uint, C.c_float, C.c_void_p
NONE = 0x3038
VERTEX_BODY = '''
// Same normalized, y-down UV contract as the Layercake/Toast quad.
void main() {
    vec2 p = vec2(float((gl_VertexID << 1) & 2), float(gl_VertexID & 2));
    gl_Position = vec4(p * 2.0 - 1.0, 0.0, 1.0);
    v_uv = vec2(p.x, 1.0 - p.y);
}
'''


def cints(values):
    return (I * len(values))(*values)


def check(condition, message):
    if not condition:
        raise RuntimeError(message)


def runtime_vertex():
    match = re.search(r'private const val VERTEX = """(.*?)"""', RUNTIME.read_text(), re.S)
    check(match, 'Actual Kotlin GLES vertex source not found')
    return match.group(1)


class Mesa:
    def __init__(self):
        os.environ.setdefault('LIBGL_ALWAYS_SOFTWARE', '1')
        os.environ.setdefault('EGL_PLATFORM', 'surfaceless')
        os.environ.setdefault('MESA_SHADER_CACHE_DISABLE', 'true')
        self.e = C.CDLL('libEGL.so.1')
        self.e.eglGetProcAddress.argtypes = [C.c_char_p]
        self.e.eglGetProcAddress.restype = V
        self.ef('eglInitialize', U, V, C.POINTER(I), C.POINTER(I))
        self.ef('eglChooseConfig', U, V, C.POINTER(I), C.POINTER(V), I, C.POINTER(I))
        self.ef('eglCreatePbufferSurface', V, V, V, C.POINTER(I))
        self.ef('eglBindAPI', U, U)
        self.ef('eglCreateContext', V, V, V, V, C.POINTER(I))
        self.ef('eglMakeCurrent', U, V, V, V, V)
        self.ef('eglDestroyContext', U, V, V)
        self.ef('eglDestroySurface', U, V, V)
        self.ef('eglTerminate', U, V)
        self.ef('eglQueryString', C.c_char_p, V, I)
        get_display = C.CFUNCTYPE(V, U, V, C.POINTER(I))(
            self.e.eglGetProcAddress(b'eglGetPlatformDisplayEXT'))
        self.display = get_display(0x31DD, None, None)
        major, minor = I(), I()
        check(self.e.eglInitialize(self.display, C.byref(major), C.byref(minor)), 'eglInitialize')
        self.egl_info = {'version': f'{major.value}.{minor.value}',
                         'vendor': self.e.eglQueryString(self.display, 0x3053).decode(),
                         'extensions': self.e.eglQueryString(self.display, 0x3055).decode().split()}
        config, count = V(), I()
        attrs = cints([0x3033, 1, 0x3040, 0x48, 0x3024, 8, 0x3023, 8,
                       0x3022, 8, 0x3021, 8, 0x3025, 0, NONE])
        check(self.e.eglChooseConfig(self.display, attrs, C.byref(config), 1, C.byref(count))
              and count.value, 'No pbuffer config supporting GL and ES3')
        self.surface = self.e.eglCreatePbufferSurface(
            self.display, config, cints([0x3057, 1, 0x3056, 1, NONE]))
        check(self.surface, 'eglCreatePbufferSurface')
        self.contexts = {}
        for name, api, attrs in [
            ('desktop', 0x30A2, [0x3098, 4, 0x30FB, 4, 0x30FD, 1, NONE]),
            ('gles', 0x30A0, [0x3098, 3, NONE]),
        ]:
            check(self.e.eglBindAPI(api), f'eglBindAPI {name}')
            ctx = self.e.eglCreateContext(self.display, config, None, cints(attrs))
            check(ctx, f'eglCreateContext {name}')
            self.contexts[name] = ctx
        self._load_gl()
        self.details = {}
        for name in self.contexts:
            self.current(name)
            names = [('vendor', 0x1F00), ('renderer', 0x1F01),
                     ('version', 0x1F02), ('shading_language_version', 0x8B8C)]
            info = {key: self.glGetString(enum).decode() for key, enum in names}
            count = I()
            self.glGetIntegerv(0x821D, C.byref(count))
            info['extensions'] = [self.glGetStringi(0x1F03, idx).decode()
                                  for idx in range(count.value)]
            limits = {}
            for key, enum in [('max_texture_size', 0x0D33), ('max_renderbuffer_size', 0x84E8),
                              ('max_fragment_uniform_vectors', 0x8DFD),
                              ('max_uniform_block_size', 0x8A30), ('max_draw_buffers', 0x8824),
                              ('max_fragment_uniform_blocks', 0x8A2D)]:
                value = I()
                self.glGetIntegerv(enum, C.byref(value))
                limits[key] = value.value
            info['limits'] = limits
            if name == 'gles':
                info['fragment_precision'] = {}
                for label, precision in [('high_float', 0x8DF2), ('high_int', 0x8DF5)]:
                    ranges, bits = (I * 2)(), I()
                    self.glGetShaderPrecisionFormat(0x8B30, precision, ranges, C.byref(bits))
                    info['fragment_precision'][label] = {'range': list(ranges), 'bits': bits.value}
            self.details[name] = info
            self.error(f'{name} context/limits')

    def ef(self, name, result, *args):
        fn = getattr(self.e, name)
        fn.argtypes, fn.restype = args, result

    def gf(self, name, result, *args):
        ptr = self.e.eglGetProcAddress(name.encode())
        check(ptr, f'GL entry point missing: {name}')
        setattr(self, name, C.CFUNCTYPE(result, *args)(ptr))

    def _load_gl(self):
        signatures = {
            'glGetString': (C.c_char_p, U), 'glGetStringi': (C.c_char_p, U, U),
            'glGetIntegerv': (None, U, C.POINTER(I)), 'glGetError': (U,),
            'glGetShaderPrecisionFormat': (None, U, U, C.POINTER(I), C.POINTER(I)),
            'glCreateShader': (U, U),
            'glShaderSource': (None, U, I, C.POINTER(C.c_char_p), C.POINTER(I)),
            'glCompileShader': (None, U), 'glGetShaderiv': (None, U, U, C.POINTER(I)),
            'glGetShaderInfoLog': (None, U, I, C.POINTER(I), V),
            'glCreateProgram': (U,), 'glAttachShader': (None, U, U), 'glLinkProgram': (None, U),
            'glGetProgramiv': (None, U, U, C.POINTER(I)),
            'glGetProgramInfoLog': (None, U, I, C.POINTER(I), V),
            'glDeleteShader': (None, U), 'glDeleteProgram': (None, U),
            'glUseProgram': (None, U), 'glGetUniformLocation': (I, U, C.c_char_p),
            'glUniform1f': (None, I, F), 'glUniform2fv': (None, I, I, C.POINTER(F)),
            'glUniform3fv': (None, I, I, C.POINTER(F)), 'glUniform4fv': (None, I, I, C.POINTER(F)),
            'glUniformMatrix4fv': (None, I, I, U, C.POINTER(F)),
            'glGenBuffers': (None, I, C.POINTER(U)), 'glBindBuffer': (None, U, U),
            'glBufferData': (None, U, C.c_ssize_t, V, U),
            'glBindBufferBase': (None, U, U, U), 'glDeleteBuffers': (None, I, C.POINTER(U)),
            'glGetUniformBlockIndex': (U, U, C.c_char_p),
            'glGetActiveUniformBlockiv': (None, U, U, U, C.POINTER(I)),
            'glUniformBlockBinding': (None, U, U, U),
            'glGetActiveUniform': (None, U, U, I, C.POINTER(I), C.POINTER(I), C.POINTER(U), V),
            'glGetActiveUniformsiv': (None, U, I, C.POINTER(U), U, C.POINTER(I)),
            'glGenVertexArrays': (None, I, C.POINTER(U)), 'glBindVertexArray': (None, U),
            'glDeleteVertexArrays': (None, I, C.POINTER(U)),
            'glGenTextures': (None, I, C.POINTER(U)), 'glBindTexture': (None, U, U),
            'glTexParameteri': (None, U, U, I),
            'glTexImage2D': (None, U, I, I, I, I, I, U, U, V),
            'glDeleteTextures': (None, I, C.POINTER(U)),
            'glGenFramebuffers': (None, I, C.POINTER(U)), 'glBindFramebuffer': (None, U, U),
            'glFramebufferTexture2D': (None, U, U, U, U, I), 'glCheckFramebufferStatus': (U, U),
            'glDeleteFramebuffers': (None, I, C.POINTER(U)),
            'glViewport': (None, I, I, I, I), 'glDisable': (None, U),
            'glClearColor': (None, F, F, F, F), 'glClear': (None, U),
            'glDrawArrays': (None, U, I, I), 'glFinish': (None,),
            'glReadPixels': (None, I, I, I, I, U, U, V), 'glPixelStorei': (None, U, I),
        }
        for name, signature in signatures.items():
            self.gf(name, *signature)

    def current(self, name):
        check(self.e.eglMakeCurrent(self.display, self.surface, self.surface,
                                   self.contexts[name]), f'eglMakeCurrent {name}')
        self.current_name = name

    def error(self, label):
        err = self.glGetError()
        check(err == 0, f'{label}: GL error 0x{err:04x}')

    def compile(self, fragment, label):
        desktop = self.current_name == 'desktop'
        vertex = ('#version 440\nlayout(location=0) out vec2 v_uv;\n' + VERTEX_BODY
                  if desktop else runtime_vertex())
        shaders = []
        logs = []
        for kind, source in [(0x8B31, vertex), (0x8B30, fragment)]:
            shader = self.glCreateShader(kind)
            encoded = C.c_char_p(source.encode())
            self.glShaderSource(shader, 1, C.byref(encoded), None)
            self.glCompileShader(shader)
            status, length = I(), I()
            self.glGetShaderiv(shader, 0x8B81, C.byref(status))
            self.glGetShaderiv(shader, 0x8B84, C.byref(length))
            log = C.create_string_buffer(max(length.value, 1))
            self.glGetShaderInfoLog(shader, len(log), None, log)
            if log.value:
                logs.append(log.value.decode())
            check(status.value, f'{label}: shader compile failed\n{log.value.decode()}')
            shaders.append(shader)
        program = self.glCreateProgram()
        for shader in shaders:
            self.glAttachShader(program, shader)
        self.glLinkProgram(program)
        status, length = I(), I()
        self.glGetProgramiv(program, 0x8B82, C.byref(status))
        self.glGetProgramiv(program, 0x8B84, C.byref(length))
        log = C.create_string_buffer(max(length.value, 1))
        self.glGetProgramInfoLog(program, len(log), None, log)
        if log.value:
            logs.append(log.value.decode())
        check(status.value, f'{label}: program link failed\n{log.value.decode()}')
        for shader in shaders:
            self.glDeleteShader(shader)
        self.error(f'compile {label}')
        return program, logs

    def verify_layout(self, program, fields, size):
        block = self.glGetUniformBlockIndex(program, b'buf')
        check(block != 0xFFFFFFFF, 'Original Qt buf UBO missing')
        driver_size = I()
        self.glGetActiveUniformBlockiv(program, block, 0x8A40, C.byref(driver_size))
        check(driver_size.value == size, f'UBO size: packed {size}, driver {driver_size.value}')
        self.glUniformBlockBinding(program, block, 0)
        count = I()
        self.glGetProgramiv(program, 0x8B86, C.byref(count))
        offsets = {name: offset for kind, name, offset in fields}
        verified = {}
        for idx in range(count.value):
            name = C.create_string_buffer(512)
            length, count_value, kind = I(), I(), U()
            self.glGetActiveUniform(program, idx, len(name), C.byref(length),
                                    C.byref(count_value), C.byref(kind), name)
            offset, index = I(), U(idx)
            self.glGetActiveUniformsiv(program, 1, C.byref(index), 0x8A3B, C.byref(offset))
            key = name.value.decode().split('.')[-1]
            check(key in offsets and offsets[key] == offset.value,
                  f'UBO offset mismatch {key}: packed {offsets.get(key)}, driver {offset.value}')
            verified[key] = offset.value
        self.error('UBO introspection')
        return {'size_bytes': size, 'driver_offsets': verified,
                'declared_offsets': offsets, 'all_declared_fields_introspected': len(verified) == len(fields)}

    def render(self, program, width, height, values=None, fields=None, ubo_size=None):
        self.glUseProgram(program)
        vao, fbo, texture, ubo = U(), U(), U(), U()
        self.glGenVertexArrays(1, C.byref(vao)); self.glBindVertexArray(vao)
        self.glGenTextures(1, C.byref(texture)); self.glBindTexture(0x0DE1, texture)
        self.glTexParameteri(0x0DE1, 0x2801, 0x2600)
        self.glTexParameteri(0x0DE1, 0x2800, 0x2600)
        self.glTexImage2D(0x0DE1, 0, 0x8058, width, height, 0, 0x1908, 0x1401, None)
        self.glGenFramebuffers(1, C.byref(fbo)); self.glBindFramebuffer(0x8D40, fbo)
        self.glFramebufferTexture2D(0x8D40, 0x8CE0, 0x0DE1, texture, 0)
        check(self.glCheckFramebufferStatus(0x8D40) == 0x8CD5, 'RGBA8 FBO incomplete')
        if fields:
            data = bytearray(ubo_size)
            for kind, name, offset in fields:
                value = values[name]
                value = value if isinstance(value, list) else [value]
                struct.pack_into('<' + 'f' * len(value), data, offset, *value)
            packed = (C.c_ubyte * len(data)).from_buffer_copy(data)
            self.glGenBuffers(1, C.byref(ubo)); self.glBindBuffer(0x8A11, ubo)
            self.glBufferData(0x8A11, len(data), packed, 0x88E0)
            self.glBindBufferBase(0x8A11, 0, ubo)
        elif values:
            for name, value in values.items():
                location = self.glGetUniformLocation(program, ('u_' + name).encode())
                if location < 0:  # Compiler-eliminated declarations are intentionally harmless.
                    continue
                if isinstance(value, list):
                    data = (F * len(value))(*value)
                    if len(value) == 16:
                        self.glUniformMatrix4fv(location, 1, 0, data)
                    else:
                        getattr(self, f'glUniform{len(value)}fv')(location, 1, data)
                else:
                    self.glUniform1f(location, value)
        self.glViewport(0, 0, width, height)
        for state in [0x0BE2, 0x0B71, 0x0B90, 0x0C11, 0x0BD0]:
            self.glDisable(state)  # Blend, depth, stencil, scissor, dither.
        if self.current_name == 'desktop':
            self.glDisable(0x8DB9)  # Disable framebuffer sRGB; both targets are linear RGBA8.
        self.glClearColor(1.0, 0.0, 1.0, 0.0); self.glClear(0x4000)
        self.glDrawArrays(0x0004, 0, 3)
        self.glFinish()
        self.glPixelStorei(0x0D05, 1)
        image = np.empty((height, width, 4), dtype=np.uint8)
        self.glReadPixels(0, 0, width, height, 0x1908, 0x1401, image.ctypes.data_as(V))
        self.error('draw and read RGBA8')
        if ubo.value:
            self.glDeleteBuffers(1, C.byref(ubo))
        self.glDeleteVertexArrays(1, C.byref(vao))
        self.glDeleteFramebuffers(1, C.byref(fbo))
        self.glDeleteTextures(1, C.byref(texture))
        return np.flipud(image).copy()

    def close(self):
        self.e.eglMakeCurrent(self.display, None, None, None)
        for context in self.contexts.values():
            self.e.eglDestroyContext(self.display, context)
        self.e.eglDestroySurface(self.display, self.surface)
        self.e.eglTerminate(self.display)


def std140(source):
    match = re.search(r'uniform\s+buf\s*\{(.*?)\}\s*ubuf;', source, re.S)
    check(match, 'Original Qt uniform block not found')
    body = re.sub(r'//[^\n]*|/\*.*?\*/', '', match.group(1), flags=re.S)
    fields, offset = [], 0
    types = {'float': (4, 4), 'vec2': (8, 8), 'vec3': (16, 12),
             'vec4': (16, 16), 'mat4': (16, 64)}
    for declaration in body.split(';'):
        if not declaration.strip():
            continue
        kind, name = declaration.split()
        alignment, length = types[kind]
        offset = (offset + alignment - 1) // alignment * alignment
        fields.append((kind, name, offset))
        offset += length
    return fields, (offset + 15) // 16 * 16


def expand_desktop(source):
    source = re.sub(r'^#extension GL_GOOGLE_include_directive\s*:\s*require\s*\n', '', source, flags=re.M)
    return re.sub(r'^#include "([^"]+)"\s*\n',
                  lambda m: (SOURCE / m.group(1)).read_text() + '\n', source, flags=re.M)


def compare(a, b):
    diff = np.abs(a.astype(np.int16) - b.astype(np.int16))
    pixel = np.max(diff, axis=2)
    return {'max_channel_error': int(diff.max()),
            'mean_channel_error': float(diff.mean()),
            'rmse_channel_error': float(np.sqrt(np.mean(diff.astype(float) ** 2))),
            'exact_pixel_percent': float(np.mean(pixel == 0) * 100),
            'within_1_pixel_percent': float(np.mean(pixel <= 1) * 100),
            'within_2_pixel_percent': float(np.mean(pixel <= 2) * 100),
            'changed_pixel_percent': float(np.mean(pixel != 0) * 100)}


def diagnostics(mesa):
    # Exercises all 32-bit uint lanes, shifts, xor and wrapped multiply in ES300.
    uint_body = '''
uint hash32(uint n) {
    n ^= n >> 16; n *= 0x7feb352du; n ^= n >> 15;
    n *= 0x846ca68bu; n ^= n >> 16; return n;
}
void main() {
    uint n = uint(gl_FragCoord.x) + uint(gl_FragCoord.y) * 65537u;
    uint h = hash32(n ^ 0xffffffffu);
    fragColor = vec4(float(h & 255u), float((h >> 8) & 255u),
                     float((h >> 16) & 255u), float((h >> 24) & 255u)) / 255.0;
}
'''
    derivative_body = '''
void main() {
    vec2 p = v_uv * vec2(7.0, 11.0);
    float z = sin(p.x) * cos(p.y);
    fragColor = vec4(clamp(dFdx(z) * 8.0 + 0.5, 0.0, 1.0),
                     clamp(dFdy(z) * 8.0 + 0.5, 0.0, 1.0),
                     clamp(fwidth(z) * 8.0, 0.0, 1.0), 1.0);
}
'''
    shared_hash_body = (SOURCE / 'background_noise.glsl').read_text() + '''
void main() {
    vec2 p = gl_FragCoord.xy - vec2(64.5, 48.5);
    float seed = float(int(gl_FragCoord.x) % 7 - 3);
    uint h = uint(backgroundHash(p, seed) * 16777216.0);
    fragColor = vec4(float(h & 255u), float((h >> 8) & 255u),
                     float((h >> 16) & 255u), 255.0) / 255.0;
}
'''
    results = {}
    for label, body in [('uint32_hash', uint_body), ('original_shared_hash', shared_hash_body),
                        ('derivatives', derivative_body)]:
        renders = {}
        for context in ('desktop', 'gles'):
            mesa.current(context)
            prefix = ('#version 440\nlayout(location=0) in vec2 v_uv;\n' if context == 'desktop'
                      else '#version 300 es\nprecision highp float;\nprecision highp int;\nin vec2 v_uv;\n')
            program, logs = mesa.compile(prefix + 'layout(location=0) out vec4 fragColor;\n' + body, label)
            renders[context] = mesa.render(program, 128, 96)
            mesa.glDeleteProgram(program)
        result = compare(renders['desktop'], renders['gles'])
        result['compiled_and_executed'] = True
        Image.fromarray(renders['gles']).save(OUTPUT / f'diagnostic-{label}.png')
        if label in ('uint32_hash', 'original_shared_hash'):
            # CPU oracle validates actual uint arithmetic, not merely two agreeing implementations.
            y, x = np.indices((96, 128), dtype=np.uint64)
            if label == 'uint32_hash':
                n = (x + np.flipud(y) * 65537) ^ 0xffffffff
            else:
                key_x = ((x.astype(np.int64) - 64) & 0xffffffff).astype(np.uint64)
                key_y = ((np.flipud(y).astype(np.int64) - 48) & 0xffffffff).astype(np.uint64)
                seed_bits = (x.astype(np.int64) % 7 - 3).astype(np.float32).view(np.uint32)
                n = ((key_x * 0x9e3779b9) ^ (key_y * 0x85ebca6b) ^ seed_bits) & 0xffffffff
            n ^= n >> 16; n = (n * 0x7feb352d) & 0xffffffff
            n ^= n >> 15; n = (n * 0x846ca68b) & 0xffffffff; n ^= n >> 16
            expected = np.stack([(n >> shift) & 255 for shift in (0, 8, 16, 24)], axis=2).astype(np.uint8)
            if label == 'original_shared_hash':
                expected[:, :, 3] = 255
            result['cpu_oracle'] = compare(expected, renders['gles'])
        else:
            result['nonconstant_rgb'] = bool(np.ptp(renders['gles'][:, :, :3]) > 0)
        result['passed'] = (result['max_channel_error'] <= 1 and
                            result.get('cpu_oracle', {}).get('max_channel_error', 0) == 0)
        results[label] = result
    return results


def contact_sheets(names, captures):
    # Deliberately use rendered output, not a reconstructed illustration.
    tile_w, tile_h, gap, label_h = 320, 180, 12, 26
    for time_value in (0, 5):
        canvas = Image.new('RGB', (4 * (tile_w + gap) + gap,
                                  4 * (tile_h + label_h + gap) + gap), '#131820')
        draw = ImageDraw.Draw(canvas)
        for idx, name in enumerate(names):
            x, y = gap + (idx % 4) * (tile_w + gap), gap + (idx // 4) * (tile_h + label_h + gap)
            draw.text((x, y + 5), name.replace('_', ' '), fill='#f0f3f7')
            canvas.paste(Image.fromarray(captures[(name, time_value, 'gles')]).convert('RGB'), (x, y + label_h))
        canvas.save(OUTPUT / f'contact-sheet-gles-t{time_value}.png')
    canvas = Image.new('RGB', (4 * (tile_w + gap) + gap,
                              4 * (tile_h * 2 + label_h * 2 + gap) + gap), '#131820')
    draw = ImageDraw.Draw(canvas)
    for idx, name in enumerate(names):
        x = gap + (idx % 4) * (tile_w + gap)
        y = gap + (idx // 4) * (tile_h * 2 + label_h * 2 + gap)
        for row, context in enumerate(('desktop', 'gles')):
            yp = y + row * (tile_h + label_h)
            draw.text((x, yp + 5), name.replace('_', ' ') + ' / ' + context + ' / 5s', fill='#f0f3f7')
            canvas.paste(Image.fromarray(captures[(name, 5, context)]).convert('RGB'), (x, yp + label_h))
    canvas.save(OUTPUT / 'contact-sheet-native-vs-gles-t5.png')
    for aspect, tile_w, tile_h, columns in [('portrait', 180, 320, 8), ('square', 256, 256, 4)]:
        rows = (len(names) + columns - 1) // columns
        canvas = Image.new('RGB', (columns * (tile_w + gap) + gap,
                                  rows * (tile_h + label_h + gap) + gap), '#131820')
        draw = ImageDraw.Draw(canvas)
        for idx, name in enumerate(names):
            x = gap + (idx % columns) * (tile_w + gap)
            y = gap + (idx // columns) * (tile_h + label_h + gap)
            draw.text((x, y + 5), name.replace('_', ' '), fill='#f0f3f7')
            path = OUTPUT / 'frames' / f'{name}-{tile_w}x{tile_h}-t5-gles.png'
            with Image.open(path) as frame:
                canvas.paste(frame.convert('RGB'), (x, y + label_h))
        canvas.save(OUTPUT / f'contact-sheet-gles-{aspect}-t5.png')


def markdown(report):
    lines = ['# Layercake desktop-to-GLES GPU verification', '',
             'Generated: ' + report['generated_utc'], '',
             '## Result', '',
             f"- Status: **{report['status']}**",
             f"- {len(report['shaders'])}/16 original GLSL 440 and generated GLSL ES 300 fragment programs compiled, linked and rendered.",
             f"- {len(report['comparisons'])} original-to-port RGBA8 frame comparisons at 0, 1 and 5 seconds; 320×180, 256×256 and 180×320.",
             f"- Worst channel error: {report['summary']['max_channel_error']} / 255; minimum exact pixel match: {report['summary']['min_exact_pixel_percent']:.6f}%.",
             f"- Entirely byte-exact frame pairs: {report['summary']['byte_exact_comparisons']}/{len(report['comparisons'])}.",
             f"- Animation detected for {sum(v['animated'] for v in report['animation'].values())}/16 shaders between sampled frames.", '',
             '## Execution evidence and limits', '',
             f"- EGL: {report['egl']['version']} ({report['egl']['vendor']}), surfaceless software rendering."]
    for context in ('desktop', 'gles'):
        info = report['contexts'][context]
        lines += [f"- {context}: {info['version']}; {info['renderer']}; shading language {info['shading_language_version']}."]
    lines += ['', 'This is actual Mesa shader compiler and rasterizer execution in separate desktop OpenGL and OpenGL ES contexts. It is not Robolectric GLES stubs. No Android emulator, physical-device driver, on-device performance, TextureView/OEM compositor, APK installation or display lifecycle is validated by this harness.', '',
              '## Method', '',
              '- Desktop fragments retain their original Qt std140 uniform block. Independently calculated packing is checked against driver-reported block size and every active uniform offset.',
              '- All 18 original source files are verified against the independently supplied source manifest SHA-256 and byte counts before rendering.',
              '- Original shared includes are expanded for desktop compilation; the include-extension directive is removed because Mesa does not support that preprocessor extension. Shader mathematics and UBO declarations are unchanged.',
              '- GLES fragments are loaded directly from app assets and the GLES vertex is read verbatim from the actual Kotlin runtime VERTEX constant. Exact floating defaults are loaded independently from the source defaults JSON.',
              '- Both programs receive identity Qt matrix, opacity 1, matching resolution and absolute time; normalized UV points downward. A fullscreen triangle supplies the same UV plane without additional transforms.',
              '- Both contexts use linear RGBA8 framebuffer textures, no blending/dithering/sRGB conversion; framebuffer bytes are flipped only when saving PNGs. GPU errors fail the run.',
              '- Acceptance: maximum 2/255 channel error, at least 99.9% pixels within 1/255, and every theme must visibly change at one tested aspect/time. Raw statistics remain available, even when exact match is better.',
              '- uint32 diagnostic verifies xor, shifts, wrapping multiplication and all four output bytes against an independent CPU oracle. An additional diagnostic runs the exact original shared backgroundHash against a CPU oracle with negative lattice coordinates and positive/negative floating seed bit patterns. Derivative diagnostic compiles/executes dFdx, dFdy and fwidth and compares contexts. Full source programs also exercise their original integer noise and derivatives.', '',
              '## Per-theme summary', '', '| Theme | Max error /255 | Minimum exact pixels | Animated |', '|---|---:|---:|---|']
    for name in report['shaders']:
        rows = [r for r in report['comparisons'] if r['shader'] == name]
        lines.append(f"| {name} | {max(r['max_channel_error'] for r in rows)} | {min(r['exact_pixel_percent'] for r in rows):.6f}% | {report['animation'][name]['animated']} |")
    lines += ['', '## Diagnostics', '', '```json', json.dumps(report['diagnostics'], indent=2), '```', '',
              'Full driver extensions, limits, precision, source/asset hashes, uniform offsets, per-frame metrics and animation deltas are in `report.json`.', '',
              '## Rendered images', '',
              '- `contact-sheet-gles-t0.png` and `contact-sheet-gles-t5.png`: all 16 actual port outputs.',
              '- `contact-sheet-native-vs-gles-t5.png`: native and GLES outputs paired for inspection.',
              '- `contact-sheet-gles-portrait-t5.png` and `contact-sheet-gles-square-t5.png`: actual alternate-aspect outputs.',
              '- `frames/`: every original and GLES framebuffer at every tested time/aspect.', '',
              'Re-run: `python scripts/verify-layercake-gpu.py` (Python NumPy/Pillow and system libEGL required).', '']
    return '\n'.join(lines)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--probe', action='store_true', help='Inspect EGL/GL capabilities only')
    args = parser.parse_args()
    OUTPUT.mkdir(parents=True, exist_ok=True)
    mesa = Mesa()
    try:
        if args.probe:
            print(json.dumps({'egl': mesa.egl_info, 'contexts': mesa.details}, indent=2))
            return 0
        defaults = json.loads((SOURCE / 'defaults.json').read_text())
        check(len(defaults) == 16, 'Expected exactly 16 source defaults')
        manifest = json.loads((SOURCE / 'manifest.json').read_text())
        check(len(manifest['files']) == 18, 'Expected 18 verified original source files')
        for name, expected in manifest['files'].items():
            data = (SOURCE / name).read_bytes()
            check(len(data) == expected['bytes'] and hashlib.sha256(data).hexdigest() == expected['sha256'],
                  f'Original source manifest mismatch: {name}')
        check(json.loads((ASSETS / 'defaults.json').read_text()) == defaults,
              'Runtime asset defaults differ from source defaults')
        names = sorted(defaults)
        for name in names:
            check((SOURCE / f'{name}.frag').is_file(), f'Missing original {name}')
            check((ASSETS / f'{name}.frag').is_file(), f'Missing generated asset {name}')
        report = {'generated_utc': datetime.now(timezone.utc).isoformat(), 'egl': mesa.egl_info,
                  'contexts': mesa.details, 'shaders': {}, 'comparisons': [], 'animation': {},
                  'diagnostics': diagnostics(mesa), 'harness_sha256': hashlib.sha256(Path(__file__).read_bytes()).hexdigest(),
                  'runtime_vertex_sha256': hashlib.sha256(runtime_vertex().encode()).hexdigest(),
                  'shared_noise_sha256': hashlib.sha256((SOURCE / 'background_noise.glsl').read_bytes()).hexdigest(),
                  'source_manifest_sha256': hashlib.sha256((SOURCE / 'manifest.json').read_bytes()).hexdigest(),
                  'original_manifest_files_verified': len(manifest['files']),
                  'defaults_sha256': hashlib.sha256((SOURCE / 'defaults.json').read_bytes()).hexdigest(),
                  'tolerance': {'max_channel_error': 2, 'min_within_1_pixel_percent': 99.9}}
        captures = {}
        frames = OUTPUT / 'frames'
        frames.mkdir(exist_ok=True)
        all_passed = all(result['passed'] for result in report['diagnostics'].values())
        for name in names:
            original = (SOURCE / f'{name}.frag').read_text()
            port = (ASSETS / f'{name}.frag').read_text()
            fields, size = std140(original)
            programs, compile_logs = {}, {}
            for context, source in [('desktop', expand_desktop(original)), ('gles', port)]:
                mesa.current(context)
                programs[context], compile_logs[context] = mesa.compile(source, name)
            mesa.current('desktop')
            layout = mesa.verify_layout(programs['desktop'], fields, size)
            record = {'original_sha256': hashlib.sha256(original.encode()).hexdigest(),
                      'gles_sha256': hashlib.sha256(port.encode()).hexdigest(),
                      'uniform_layout': layout, 'compile_logs': compile_logs,
                      'uses_derivatives': bool(re.search(r'\b(?:dFdx|dFdy|fwidth)\s*\(', original)),
                      'uses_integer_noise': 'background_noise.glsl' in original}
            report['shaders'][name] = record
            deltas = []
            for width, height in [(320, 180), (256, 256), (180, 320)]:
                time_zero = None
                for time_value in (0, 1, 5):
                    values = dict(defaults[name])
                    values.update(qt_Matrix=[1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1],
                                  qt_Opacity=1.0, layercake_time=float(time_value),
                                  layercake_resolution=[float(width), float(height)])
                    rendered = {}
                    for context in ('desktop', 'gles'):
                        mesa.current(context)
                        rendered[context] = mesa.render(programs[context], width, height, values,
                                                        fields if context == 'desktop' else None, size)
                        Image.fromarray(rendered[context]).save(frames / f'{name}-{width}x{height}-t{time_value}-{context}.png')
                        if (width, height) == (320, 180):
                            captures[name, time_value, context] = rendered[context]
                    stats = compare(rendered['desktop'], rendered['gles'])
                    stats.update(shader=name, width=width, height=height, time_seconds=time_value,
                                 opaque=bool(np.all(rendered['gles'][:, :, 3] == 255)),
                                 nonconstant_rgb=bool(np.ptp(rendered['gles'][:, :, :3]) > 0))
                    stats['passed'] = (stats['max_channel_error'] <= 2 and
                                       stats['within_1_pixel_percent'] >= 99.9 and
                                       stats['opaque'] and stats['nonconstant_rgb'])
                    report['comparisons'].append(stats)
                    all_passed &= stats['passed']
                    if time_zero is None:
                        time_zero = rendered['gles']
                    else:
                        delta = compare(time_zero, rendered['gles'])
                        delta.update(width=width, height=height, from_time_seconds=0, to_time_seconds=time_value)
                        deltas.append(delta)
            animated = any(d['changed_pixel_percent'] > 0 for d in deltas)
            report['animation'][name] = {'animated': animated, 'time_zero_deltas': deltas}
            all_passed &= animated
            for context in ('desktop', 'gles'):
                mesa.current(context); mesa.glDeleteProgram(programs[context])
            rows = [r for r in report['comparisons'] if r['shader'] == name]
            print(f"{name}: 9 frames; max error {max(r['max_channel_error'] for r in rows)}/255; "
                  f"min exact {min(r['exact_pixel_percent'] for r in rows):.6f}%; animated {animated}", flush=True)
        contact_sheets(names, captures)
        report['summary'] = {'max_channel_error': max(r['max_channel_error'] for r in report['comparisons']),
                             'byte_exact_comparisons': sum(r['max_channel_error'] == 0 for r in report['comparisons']),
                             'min_exact_pixel_percent': min(r['exact_pixel_percent'] for r in report['comparisons']),
                             'min_within_1_pixel_percent': min(r['within_1_pixel_percent'] for r in report['comparisons']),
                             'comparisons_passed': sum(r['passed'] for r in report['comparisons']),
                             'comparisons_total': len(report['comparisons'])}
        report['status'] = 'PASS' if all_passed else 'FAIL'
        (OUTPUT / 'report.json').write_text(json.dumps(report, indent=2) + '\n')
        (OUTPUT / 'REPORT.md').write_text(markdown(report))
        print(json.dumps({'status': report['status'], **report['summary']}, indent=2))
        return 0 if all_passed else 1
    finally:
        mesa.close()


if __name__ == '__main__':
    sys.exit(main())

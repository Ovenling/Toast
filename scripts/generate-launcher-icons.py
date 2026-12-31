#!/usr/bin/env python3
"""Deterministic Android packaging of the supplied icon; no redrawn artwork.

Pillow handles density resampling. Palette-segment matting separates the original
flat background and builds Android's one-channel themed mask from the same pixels.
"""
from pathlib import Path
import hashlib, json
import numpy as np
from PIL import Image, ImageDraw

ROOT=Path(__file__).resolve().parents[1]
SOURCE=ROOT/'docs/design/icon/toast-icon-source.png'
RES=ROOT/'app/src/main/res'
EVIDENCE=ROOT/'app/build/verification/launcher-icon'
SHA='0a394e9778870e2246b75e63736e36469a5edeeffa80e6c6f49577346c9b7276'
BACKGROUND=(23,33,45)
DENSITIES={'mdpi':1,'hdpi':1.5,'xhdpi':2,'xxhdpi':3,'xxxhdpi':4}


def palette_masks(source):
    pixels=np.asarray(source,dtype=np.float64)
    rgb=pixels[...,:3]
    dark=np.array(BACKGROUND);crust=np.array((229,199,143))
    bread=np.array((255,241,207));butter=np.array((255,195,75))
    # Each antialiased boundary is a segment joining two supplied flat colors.
    pairs=((dark,crust,0.,1.),(crust,bread,1.,0.),(bread,butter,0.,1.))
    error=np.full(rgb.shape[:2],np.inf);mono=np.zeros_like(error)
    for left,right,lv,rv in pairs:
        delta=right-left
        t=np.clip(np.sum((rgb-left)*delta,axis=2)/np.dot(delta,delta),0,1)
        diff=np.sum((rgb-(left+t[...,None]*delta))**2,axis=2)
        better=diff<error
        mono[better]=(lv+t*(rv-lv))[better];error=np.minimum(error,diff)
    mono*=pixels[...,3]/255
    mask=Image.fromarray(np.rint(mono*255).astype('uint8'))
    monochrome=Image.new('RGBA',source.size,'white');monochrome.putalpha(mask)
    # Keep every interior source pixel. Recover only the original crust edge
    # alpha against the known flat background, so there is no baked outer tile.
    foreground=pixels.copy()
    edge=rgb[...,0]<crust[0]
    delta=crust-dark
    alpha=np.clip(np.sum((rgb-dark)*delta,axis=2)/np.dot(delta,delta),0,1)
    foreground[edge,:3]=crust
    foreground[edge,3]=np.rint(alpha[edge]*pixels[edge,3])
    foreground[foreground[...,3]==0,:3]=0
    return Image.fromarray(foreground.astype('uint8')),monochrome


def adaptive_layer(source,scale):
    canvas=Image.new('RGBA',(int(108*scale),)*2)
    icon=source.resize((int(72*scale),)*2,Image.Resampling.LANCZOS)
    canvas.alpha_composite(icon,(int(18*scale),)*2)
    return canvas


def main():
    assert hashlib.sha256(SOURCE.read_bytes()).hexdigest()==SHA,'Source artwork changed'
    source=Image.open(SOURCE).convert('RGBA')
    foreground,monochrome=palette_masks(source)
    generated=[]
    for density,scale in DENSITIES.items():
        directory=RES/f'mipmap-{density}';directory.mkdir(parents=True,exist_ok=True)
        size=int(48*scale)
        legacy=source.resize((size,size),Image.Resampling.LANCZOS)
        # Round fallback is the identical source composition on its flat original
        # background, clipped only by a circle as Android's roundIcon requires.
        large=Image.new('RGBA',(512,512),(*BACKGROUND,255));large.alpha_composite(source)
        circle=Image.new('L',(512,512));ImageDraw.Draw(circle).ellipse((0,0,511,511),fill=255)
        large.putalpha(circle)
        outputs={'ic_launcher':legacy,'ic_launcher_round':large.resize((size,size),Image.Resampling.LANCZOS),'ic_launcher_foreground':adaptive_layer(foreground,scale),'ic_launcher_monochrome':adaptive_layer(monochrome,scale)}
        for name,im in outputs.items():
            path=directory/(name+'.png');im.save(path,optimize=True)
            generated.append({'path':str(path.relative_to(ROOT)),'width':im.width,'height':im.height,'sha256':hashlib.sha256(path.read_bytes()).hexdigest()})
    EVIDENCE.mkdir(parents=True,exist_ok=True)
    (EVIDENCE/'asset-manifest.json').write_text(json.dumps({'source_sha256':SHA,'adaptive_canvas_dp':108,'source_canvas_placement_dp':72,'adaptive_inset_dp':18,'background':'#17212D','artwork_redrawn':False,'generated':generated},indent=2)+'\n')

if __name__=='__main__':main()

#!/usr/bin/env python3
"""يجمع عدة لقطات شاشة في صورة واحدة أفقية لمراجعتها دفعة واحدة. الاستعمال: montage.py out.png in1.png in2.png ... [--w 380]"""
import sys
from PIL import Image
args = sys.argv[1:]
w = 380
if '--w' in args:
    i = args.index('--w'); w = int(args[i + 1]); del args[i:i + 2]
out, files = args[0], args[1:]
imgs = []
for f in files:
    im = Image.open(f).convert('RGB')
    h = int(im.height * w / im.width)
    imgs.append(im.resize((w, h), Image.LANCZOS))
H = max(i.height for i in imgs)
canvas = Image.new('RGB', (w * len(imgs) + 12 * (len(imgs) - 1), H), (200, 205, 212))
x = 0
for im in imgs:
    canvas.paste(im, (x, 0)); x += w + 12
canvas.save(out)
print(out, canvas.size)

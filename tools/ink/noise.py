"""물속 안개와 필름 결에 쓰는 이어지는 잡음 그림을 만든다: python tools/ink/noise.py"""
import pathlib
import numpy as np
from PIL import Image
from scipy.ndimage import gaussian_filter
r = np.random.default_rng(7); N = 256
def layers(sizes):
    a = np.zeros((N, N))
    for s, w in sizes:
        g = gaussian_filter(r.standard_normal((N, N)), s, mode='wrap'); a += w * g / g.std()
    return (a - a.min()) / (a.max() - a.min())
haze = layers([(28, 1), (14, .55), (7, .3), (3.5, .16)])
grain = np.clip(0.5 + gaussian_filter(r.standard_normal((N, N)), .5, mode='wrap') * .55, 0, 1)
out = pathlib.Path(__file__).resolve().parents[2] / 'app/src/main/assets/ink/noise.png'
Image.fromarray((np.dstack([haze, grain, layers([(5, 1), (2, .5)])]) * 255).astype('uint8')).save(out)

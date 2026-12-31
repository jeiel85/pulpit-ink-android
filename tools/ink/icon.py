"""앱 아이콘: 세 안료가 풀리는 잉크 한 방울. 속의 무늬는 앱의 셰이더로 그린다.
쓰는 법: python tools/ink/icon.py"""
import pathlib, subprocess, sys, tempfile
import numpy as np
from PIL import Image, ImageDraw, ImageFilter
ROOT = pathlib.Path(__file__).resolve().parents[2]
R = ROOT / 'app/src/main/res'; N = 1024
def outline(cx, top, w, h, k=1):
    """Look.kt의 drop()과 같은 꼴."""
    r = w * .40; cy = top + h - r; pts = []; at = (cx, top)
    for c1, c2, to in (((cx + w * .05, top + h * .24), (cx + r, cy - r * .95), (cx + r, cy)), ((cx + r, cy + r * .56), (cx + r * .56, cy + r), (cx, cy + r)), ((cx - r * .56, cy + r), (cx - r, cy + r * .56), (cx - r, cy)), ((cx - r, cy - r * .95), (cx - w * .05, top + h * .24), (cx, top))):
        for t in np.linspace(0, 1, 60): pts.append(tuple(k * ((1 - t) ** 3 * a + 3 * (1 - t) ** 2 * t * b + 3 * (1 - t) * t * t * c + t ** 3 * d) for a, b, c, d in zip(at, c1, c2, to)))
        at = to
    return pts, (cx, cy, r)
def art(swirl, scale):
    """투명한 바탕 위의 방울. scale은 방울 높이가 그림에서 차지하는 몫."""
    h = N * scale; w = h * .80; top = N * .5 - h * .54; pts, (cx, cy, r) = outline(N / 2, top, w, h)
    big = Image.new('L', (N * 3, N * 3), 0); ImageDraw.Draw(big).polygon([(x * 3, y * 3) for x, y in pts], fill=255); mask = np.asarray(big.resize((N, N), Image.LANCZOS)) / 255.
    yy, xx = np.mgrid[0:N, 0:N].astype(float); u = (xx - cx) / r; v = (yy - cy) / r; d = np.clip(np.hypot(u, np.where(v < 0, v * .42, v)), 0, 1)
    # 둥근 물이 속을 볼록하게 키워 보여 준다.
    bulge = .70 + .30 * d ** 2.4; tall, wide = swirl.shape[:2]
    sx = np.clip((.5 + u * .47 * bulge) * wide, 0, wide - 1).astype(int); sy = np.clip((.60 + v * .245) * tall, 0, tall - 1).astype(int)
    c = (swirl[sy, sx] / 255.) ** 2.2
    soft = np.asarray(Image.fromarray((mask * 255).astype('uint8')).filter(ImageFilter.GaussianBlur(r * .16))) / 255.
    edge = np.clip(1 - (soft - .5) * 2, 0, 1) * mask
    light = np.clip(-(u * .55 + v * .62) + .2, 0, 1)
    c = c * 2.35 * (1 - .60 * edge[..., None]) + np.array([.004, .010, .034])
    c += (edge ** 2 * light)[..., None] * np.array([.55, .70, 1.]) * .34 + (edge ** 2 * np.clip(u * .35 + v * .9 - .35, 0, 1))[..., None] * np.array([1., .55, .22]) * .8
    gl = Image.new('L', (N, N), 0); ImageDraw.Draw(gl).ellipse((cx - r * .60, cy - r * .78, cx - r * .40, cy - r * .26), fill=255); gl = np.asarray(gl.rotate(-20, center=(cx - r * .48, cy - r * .55)).filter(ImageFilter.GaussianBlur(r * .035))) / 255.
    c = c * (1 - gl[..., None] * .82) + gl[..., None] * .82 * np.array([1., .97, .92])
    rgb = np.clip(c / (1 + .28 * c.max(-1, keepdims=True)), 0, 1) ** (1 / 2.2)
    return Image.fromarray((np.dstack([rgb, mask]) * 255).astype('uint8'), 'RGBA'), pts, (cx, cy, r)
def ground(cx, cy, r):
    yy, xx = np.mgrid[0:N, 0:N].astype(float); d = np.hypot(xx - cx, yy - cy) / r
    g = np.exp(-(d / 1.75) ** 2)[..., None] * np.array([14, 30, 84]) + np.array([4, 6, 16]) + np.clip(1 - yy / N, 0, 1)[..., None] * np.array([4, 8, 22])
    return Image.fromarray(np.clip(g, 0, 255).astype('uint8'), 'RGB')
def main():
    with tempfile.TemporaryDirectory() as t:
        p = pathlib.Path(t) / 's.png'; subprocess.run([sys.executable, str(ROOT / 'tools/ink/preview.py'), str(p), '840x1400', 'at:24,floor:0.05,gap:0.16,size:0.07,force:0.6,tint:18,fade:0.01'], check=True); swirl = np.asarray(Image.open(p).convert('RGB')).astype(float)
    drop, pts, ball = art(swirl, .74); back = ground(*ball); full = back.copy(); full.paste(drop, (0, 0), drop)
    for n in (1024, 512): full.resize((n, n), Image.LANCZOS).save(ROOT / f'art/icon-{n}.png'); full.resize((n, n), Image.LANCZOS).save(ROOT / f'play-console/assets/icon-{n}.png')
    full.save(ROOT / 'docs/assets/icon-1024.png'); full.resize((192, 192), Image.LANCZOS).save(ROOT / 'docs/assets/icon.png')
    # 적응형 아이콘은 가운데 66/108만 늘 보인다.
    small, sp, _ = art(swirl, .60); small.resize((432, 432), Image.LANCZOS).save(R / 'drawable-nodpi/ic_launcher_art.webp', quality=92, method=6)
    mono = Image.new('L', (N * 2, N * 2), 0); ImageDraw.Draw(mono).polygon([(x * 2, y * 2) for x, y in sp], fill=255); m = Image.new('RGBA', (432, 432), (255, 255, 255, 0)); m.putalpha(mono.resize((432, 432), Image.LANCZOS)); m.save(R / 'drawable-nodpi/ic_launcher_mono.webp', lossless=True)
    small.save(ROOT / 'play-console/assets/adaptive-foreground-1024.png'); back.save(ROOT / 'play-console/assets/adaptive-background-1024.png'); back.resize((432, 432), Image.LANCZOS).save(R / 'drawable-nodpi/ic_launcher_deep.webp', quality=90, method=6)
    for name, n in (('mdpi', 48), ('hdpi', 72), ('xhdpi', 96), ('xxhdpi', 144), ('xxxhdpi', 192)):
        for shape in ('', '_round'):
            cut = Image.new('L', (n * 4, n * 4), 0); d = ImageDraw.Draw(cut)
            d.ellipse((0, 0, n * 4 - 1, n * 4 - 1), fill=255) if shape else d.rounded_rectangle((0, 0, n * 4 - 1, n * 4 - 1), n * .9, fill=255)
            one = full.resize((n, n), Image.LANCZOS).convert('RGBA'); one.putalpha(cut.resize((n, n), Image.LANCZOS)); one.save(R / f'mipmap-{name}/ic_launcher{shape}.webp', quality=92, method=6)
main()

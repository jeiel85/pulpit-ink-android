"""스토어와 소개 페이지에 쓸 그림을 앱의 셰이더와 앱의 화면으로 만든다.
쓰는 법: python tools/store/shots.py [scenes|sheets]
  scenes  물과 잉크를 그린다(헤드리스 Chrome). 이어서 gradlew :app:testDebugUnitTest --tests '*StoreShotsTest*'가 화면을 얹는다
  sheets  얹은 화면과 대표 그림을 play-console/assets와 docs/assets에 넣는다"""
import pathlib, subprocess, sys
from PIL import Image, ImageDraw, ImageFilter, ImageFont
ROOT = pathlib.Path(__file__).resolve().parents[2]
B = ROOT / 'app/build/store'; S = ROOT / 'play-console/assets'; W = ROOT / 'docs/assets'
VOICE = 'at:31.1,pen:1.5,floor:0.354'
PHONE = {'1-recording': VOICE, '2-writing': 'at:15.4,floor:0.16', '3-listening': 'at:23,floor:0.16,veil:0.62', '4-shelf': 'at:27.5,floor:0.16,veil:0.6', '5-outline': 'at:19,floor:0.16,veil:0.8', '6-ready': 'at:9.3,floor:0.16,gap:0.09,force:0.42'}
TABLET = {'tablet-1-recording': VOICE, 'tablet-2-listening': PHONE['3-listening'], 'tablet-3-shelf': PHONE['4-shelf'], 'tablet-4-writing': PHONE['2-writing']}
WIDE = 'at:28,floor:0.02,gap:0.3,size:0.075,force:0.8,tint:12,fade:0.015'
def draw(name, size, spec):
    out = B / f'{name}.png'; subprocess.run([sys.executable, str(ROOT / 'tools/ink/preview.py'), str(out), size, spec], check=True); print(out.name)
def scenes():
    B.mkdir(parents=True, exist_ok=True)
    for n, s in PHONE.items(): draw(f'{n}.scene', '1080x2160', s)
    for n, s in TABLET.items(): draw(f'{n}.scene', '1600x2560', s)
    # 잉크는 가운데에서 떨어지므로 넓게 그린 뒤 왼쪽을 잘라 글 자리를 만든다.
    for n, w, h, x, wide in (('feature', 2760, 1000, 60, 2048), ('hero', 2200, 900, 90, 1600)):
        draw(n, f'{w}x{h}', WIDE); Image.open(B / f'{n}.png').crop((x, 0, x + wide, h)).save(B / f'{n}.png')
def title(im, name, line, x, big, small):
    w, h = im.size; shade = Image.new('L', im.size, 0); ImageDraw.Draw(shade).ellipse((-w * .2, h * .12, w * .62, h * .88), fill=170)
    im = Image.composite(Image.new('RGB', im.size, (2, 3, 8)), im, shade.filter(ImageFilter.GaussianBlur(w // 12))); d = ImageDraw.Draw(im); f = ROOT / 'app/src/main/res/font'
    d.text((x, h * .5 - big * .95), name, (237, 230, 216), ImageFont.truetype(str(f / 'serif_semibold.ttf'), big)); d.text((x + 3, h * .5 + big * .42), line, (237, 230, 216), ImageFont.truetype(str(f / 'serif_regular.ttf'), small)); return im
def sheets():
    for folder, names in (('phone', PHONE), ('tablet-10', TABLET)):
        d = S / 'screenshots' / folder; d.mkdir(parents=True, exist_ok=True)
        for old in d.glob('*.png'): old.unlink()
        for n in names: Image.open(B / f'{n}.png').convert('RGB').save(d / f"{n.removeprefix('tablet-')}.png", optimize=True)
    line = '목소리가 잉크가 되고, 글이 됩니다'
    f = title(Image.open(B / 'feature.png').convert('RGB').resize((1024, 500), Image.LANCZOS), 'Pulpit Ink', line, 64, 82, 29)
    f.save(S / 'feature-graphic-1024x500.png', optimize=True); f.save(W / 'feature.png', optimize=True)
    h = Image.open(B / 'hero.png').convert('RGB'); h.save(W / 'hero.jpg', quality=84, optimize=True, progressive=True)
    title(h, 'Pulpit Ink', line, 100, 128, 45).save(S / 'landing-hero-1600x900.png', optimize=True)
    for n in PHONE: Image.open(B / f'{n}.png').convert('RGB').resize((540, 1080), Image.LANCZOS).save(W / f'screen-{n}.jpg', quality=84, optimize=True, progressive=True)
{'scenes': scenes, 'sheets': sheets}[sys.argv[1] if len(sys.argv) > 1 else 'scenes']()

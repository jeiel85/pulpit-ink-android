"""앱이 쓰는 잉크 셰이더를 PC 그래픽카드로 돌려, 정한 때의 모습을 한 줄에 늘어놓는다.
쓰는 법: python tools/ink/preview.py 나올파일.png [칸너비x칸높이] 이름:값,이름:값 ...
칸마다 at(몇 초째)과 preview.js의 K에 있는 이름을 적으면 그 값으로 그린다."""
import base64, json, pathlib, subprocess, sys, tempfile
ROOT = pathlib.Path(__file__).resolve().parents[2]
A = ROOT / 'app/src/main/assets/ink'
CHROME = r'C:\Program Files\Google\Chrome\Application\chrome.exe'
def main():
    out = pathlib.Path(sys.argv[1]).resolve(); args = sys.argv[2:]; w, h = 405, 860
    if args and 'x' in args[0] and ':' not in args[0]: w, h = map(int, args.pop(0).split('x'))
    shots = [{k: float(v) for k, v in (kv.split(':') for kv in s.split(','))} for s in args]
    src = {p.name: p.read_text(encoding='utf8') for p in A.iterdir() if p.suffix in ('.frag', '.vert')}
    noise = 'data:image/png;base64,' + base64.b64encode((A / 'noise.png').read_bytes()).decode()
    js = (ROOT / 'tools/ink/preview.js').read_text(encoding='utf8')
    html = f'<style>*{{margin:0}}body{{background:#000;width:{len(shots)*w}px;font-size:0;white-space:nowrap}}pre{{color:#f66;font:14px monospace;white-space:pre-wrap}}</style><body><script>const SRC={json.dumps(src)},NOISE={json.dumps(noise)},SHOTS={json.dumps(shots)},W={w},H={h};{js}</script>'
    with tempfile.TemporaryDirectory(ignore_cleanup_errors=True) as t:
        p = pathlib.Path(t) / 'p.html'; p.write_text(html, encoding='utf8'); out.unlink(missing_ok=True)
        r = subprocess.run([CHROME, '--headless=new', '--use-angle=d3d11', '--ignore-gpu-blocklist', '--force-high-performance-gpu', '--hide-scrollbars', '--no-first-run', f'--user-data-dir={t}/u', f'--window-size={len(shots)*w},{h}', '--virtual-time-budget=20000', '--timeout=60000', f'--screenshot={out}', p.as_uri()], capture_output=True, text=True, timeout=110)
        if not out.exists(): print(r.stderr[-2000:]); sys.exit(1)
main()

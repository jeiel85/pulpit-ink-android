const say = m => { const p = document.createElement('pre'); p.textContent = m; document.body.appendChild(p); };
// InkFeed.kt와 같은 셈: 목소리 크기와 높낮이를 떨어지는 세 방울로 바꾼다.
function inkState(v, hue, lane, t, K) {
  const x = 0.5 + 0.055 * Math.sin(t * 0.37) + 0.03 * Math.sin(t * 0.91), gap = K.gap + 0.02 * v;
  const mix = [0.55 + 0.45 * (1 - hue), 0.35 + 0.65 * (1 - Math.abs(hue - 0.5) * 2), 0.25 + 0.75 * hue], p = Math.pow(v, 1.4);
  const drop = [0, 1, 2].map(i => [x + (i - 1) * gap / (W / H) * 0.5 + lane * 0.03, K.top, K.size * (0.8 + 0.7 * v), K.force * p * (0.7 + 0.5 * mix[i])]);
  const tint = [0, 1, 2].map(i => [0, 1, 2].map(j => i === j ? K.tint * p * mix[i] : 0));
  return { drop, tint, pen: [0.12 + 0.76 * ((t / 20) % 1), K.floor - 0.06, 0.16, K.pen] };
}
(async () => {
  const img = await new Promise((ok, no) => { const i = new Image(); i.onload = () => ok(i); i.onerror = no; i.src = NOISE; });
  const cv = document.createElement('canvas'); cv.width = W; cv.height = H;
  const gl = cv.getContext('webgl2', { preserveDrawingBuffer: true, antialias: false }); gl.getExtension('EXT_color_buffer_float'); gl.getExtension('OES_texture_float_linear');
  const head = '#version 300 es\nprecision highp float;precision highp int;precision highp sampler2D;\n';
  const make = f => { const p = gl.createProgram(); for (const [t, s] of [[gl.VERTEX_SHADER, SRC['quad.vert']], [gl.FRAGMENT_SHADER, SRC[f]]]) { const o = gl.createShader(t); gl.shaderSource(o, head + s); gl.compileShader(o); if (!gl.getShaderParameter(o, gl.COMPILE_STATUS)) say(f + '\n' + gl.getShaderInfoLog(o)); gl.attachShader(p, o); } gl.linkProgram(p); return p; };
  const P = {}; for (const n of ['flow', 'diverge', 'press', 'settle', 'ink', 'show']) P[n] = make(n + '.frag');
  const b = gl.createBuffer(); gl.bindBuffer(gl.ARRAY_BUFFER, b); gl.bufferData(gl.ARRAY_BUFFER, new Float32Array([-1, -1, 3, -1, -1, 3]), gl.STATIC_DRAW); gl.enableVertexAttribArray(0); gl.vertexAttribPointer(0, 2, gl.FLOAT, false, 0, 0);
  const noise = gl.createTexture(); gl.bindTexture(gl.TEXTURE_2D, noise); gl.texImage2D(gl.TEXTURE_2D, 0, gl.RGBA, gl.RGBA, gl.UNSIGNED_BYTE, img); gl.generateMipmap(gl.TEXTURE_2D);
  const buf = (w, h, mip) => { const t = gl.createTexture(); gl.bindTexture(gl.TEXTURE_2D, t); gl.texStorage2D(gl.TEXTURE_2D, mip ? 8 : 1, gl.RGBA16F, w, h); gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MIN_FILTER, mip ? gl.LINEAR_MIPMAP_LINEAR : gl.LINEAR); gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MAG_FILTER, gl.LINEAR); for (const k of [gl.TEXTURE_WRAP_S, gl.TEXTURE_WRAP_T]) gl.texParameteri(gl.TEXTURE_2D, k, gl.CLAMP_TO_EDGE); const f = gl.createFramebuffer(); gl.bindFramebuffer(gl.FRAMEBUFFER, f); gl.framebufferTexture2D(gl.FRAMEBUFFER, gl.COLOR_ATTACHMENT0, gl.TEXTURE_2D, t, 0); gl.clearColor(0, 0, 0, 1); gl.clear(gl.COLOR_BUFFER_BIT); return { t, f, w, h }; };
  const run = (name, to, u, tex) => {
    const p = P[name]; gl.useProgram(p);
    for (const k in u) { const l = gl.getUniformLocation(p, k); if (!l) continue; const v = u[k]; if (!Array.isArray(v)) gl.uniform1f(l, v); else if (Array.isArray(v[0])) gl['uniform' + v[0].length + 'fv'](l, v.flat()); else gl['uniform' + v.length + 'fv'](l, v); }
    Object.entries(tex).forEach(([n, t], i) => { gl.activeTexture(gl.TEXTURE0 + i); gl.bindTexture(gl.TEXTURE_2D, t); gl.uniform1i(gl.getUniformLocation(p, n), i); });
    gl.bindFramebuffer(gl.FRAMEBUFFER, to ? to.f : null); gl.viewport(0, 0, to ? to.w : W, to ? to.h : H); gl.drawArrays(gl.TRIANGLES, 0, 3);
  };
  const asp = W / H, small = Math.min(W, H);
  for (const s of SHOTS) {
    const K = Object.assign({ at: 12, grid: 190, dye: 540, curl: 0.02, fall: 0.15, drag: 0.986, fade: 0.03, floor: 0.30, press: 20, force: 0.5, tint: 16, size: 0.035, top: 0.95, pen: 0, crop: 0.92, gap: 0.12, veil: 0, dim: 1 }, s);
    const g = n => [Math.round(W / small * n), Math.round(H / small * n)], [fw, fh] = g(K.grid), [iw, ih] = g(K.dye);
    let f1 = buf(fw, fh), f2 = buf(fw, fh), d = buf(fw, fh), p1 = buf(fw, fh), p2 = buf(fw, fh), i1 = buf(iw, ih, 1), i2 = buf(iw, ih, 1);
    const cell = [1 / fw, 1 / fh], fine = [1 / iw, 1 / ih], dt = 1 / 30;
    let voice = 0, seed = 5, syl = 0, amp = 0, hue = 0.4, rest = 0, lane = 0; const rnd = () => (seed = (seed * 16807) % 2147483647) / 2147483647;
    const N = Math.floor(K.at * 30);
    for (let n = 0; n < N; n++) {
      const t = n * dt;
      // 말의 흐름을 흉내 낸다: 한 초에 네댓 음절, 구절 사이에는 숨.
      if (rest > 0) { rest -= dt; amp = 0; } else { syl -= dt; if (syl <= 0) { syl = 0.13 + rnd() * 0.16; amp = rnd() < 0.07 ? (rest = 0.4 + rnd() * 0.8, 0) : 0.35 + rnd() * 0.65; hue = Math.min(1, Math.max(0, hue + (rnd() - 0.5) * 0.7)); lane = rnd() - 0.5; } }
      voice += (amp - voice) * (amp > voice ? 0.55 : 0.22);
      const u = inkState(voice, hue, lane, t, K);
      const base = { uCell: cell, uAspect: asp, uDt: dt, uTime: t, uCurl: K.curl * 30, uFall: K.fall, uDrag: K.drag, uDrop: u.drop, uPen: u.pen };
      run('flow', f2, base, { uFlow: f1.t, uInk: i1.t }); [f1, f2] = [f2, f1];
      run('diverge', d, base, { uFlow: f1.t });
      for (let k = 0; k < K.press; k++) { run('press', p2, { uCell: cell, uKeep: k ? 1 : 0.8 }, { uPress: p1.t, uDiv: d.t }); [p1, p2] = [p2, p1]; }
      run('settle', f2, base, { uFlow: f1.t, uPress: p1.t }); [f1, f2] = [f2, f1];
      run('ink', i2, { ...base, uCell: fine, uGrid: cell, uFade: K.fade, uFloor: K.floor, uTint: u.tint }, { uInk: i1.t, uFlow: f1.t }); [i1, i2] = [i2, i1];
      if (n === N - 1) { gl.activeTexture(gl.TEXTURE0); gl.bindTexture(gl.TEXTURE_2D, i1.t); gl.generateMipmap(gl.TEXTURE_2D); run('show', null, { ...base, uCell: fine, uVeil: K.veil, uDim: K.dim, uShow: 1, uCrop: K.crop, uVoice: voice }, { uInk: i1.t, uNoise: noise }); }
    }
    const c = document.createElement('canvas'); c.width = W; c.height = H; c.getContext('2d').drawImage(cv, 0, 0); document.body.appendChild(c);
  }
})().catch(e => say(String(e.stack || e)));

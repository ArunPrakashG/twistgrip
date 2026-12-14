// Twistgrip watch face mockup: riding, parked and always-on, with the sequential indicator glow.
// Shared by watch-face.html; draws into <svg id="wf"> and animates with requestAnimationFrame.
(function () {
  const s = document.getElementById('wf'), NS = 'http://www.w3.org/2000/svg';
  const V = '#D0FA40', A = '#FFB02B', R = '#FC4B44', T = '#18191D', T2 = '#BABEC6', T3 = '#8E929B';
  const el = (n, a, txt, parent) => {
    const e = document.createElementNS(NS, n);
    for (const k in a) e.setAttribute(k, a[k]);
    if (txt != null) e.textContent = txt;
    (parent || s).appendChild(e);
    return e;
  };
  const pt = (cx, cy, r, d) => { const t = d * Math.PI / 180; return [cx + r * Math.sin(t), cy - r * Math.cos(t)]; };
  const arc = (cx, cy, r, a0, a1, c, w, cap, p) => {
    const [x0, y0] = pt(cx, cy, r, a0), [x1, y1] = pt(cx, cy, r, a1);
    el('path', { d: `M${x0} ${y0}A${r} ${r} 0 ${a1 - a0 > 180 ? 1 : 0} 1 ${x1} ${y1}`, fill: 'none', stroke: c, 'stroke-width': w, 'stroke-linecap': cap || 'round' }, null, p);
  };
  const txt = (x, y, t, size, fill, w, anchor) =>
    el('text', { x, y, 'font-size': size, fill, 'font-weight': w || 400, 'text-anchor': anchor || 'middle', 'font-family': 'Archivo, Inter, system-ui, sans-serif' }, t);
  const pump = (x, y, c) => {
    el('rect', { x: x - 5, y: y - 6, width: 8, height: 12, rx: 1.5, fill: c });
    el('path', { d: `M${x + 3} ${y - 3}h2.5v7h1.5v-8l-2-2`, fill: 'none', stroke: c, 'stroke-width': 1.3 });
  };

  const defs = el('defs', {});
  const blur = el('filter', { id: 'glowblur', x: '-30%', y: '-30%', width: '160%', height: '160%' }, null, defs);
  el('feGaussianBlur', { stdDeviation: 7 }, null, blur);

  // One glow per side per face: a gradient from the centre line out to the bezel, restopped every frame.
  const glows = [];
  function glowLayer(id, cx, cy, side) {
    const clip = el('clipPath', { id: 'clip' + id }, null, defs);
    el('circle', { cx, cy, r: 106 }, null, clip);
    const g = el('linearGradient', { id: 'grad' + id, x1: side > 0 ? 0 : 1, x2: side > 0 ? 1 : 0, y1: 0, y2: 0 }, null, defs);
    const stops = [];
    for (let i = 0; i <= 10; i++) stops.push(el('stop', { offset: i / 10, 'stop-color': A, 'stop-opacity': 0 }, null, g));
    const grp = el('g', { 'clip-path': `url(#clip${id})` });
    el('rect', { x: side > 0 ? cx : cx - 112, y: cy - 112, width: 112, height: 224, fill: `url(#grad${id})`, filter: 'url(#glowblur)' }, null, grp);
    glows.push({ side, stops });
  }

  function face(cx, cy, mode, label) {
    const amb = mode === 'ambient';
    el('circle', { cx, cy, r: 112, fill: '#3a3b40' });
    el('circle', { cx, cy, r: 106, fill: '#000' });
    if (mode === 'ride') { glowLayer('L' + cx, cx, cy, -1); glowLayer('R' + cx, cx, cy, 1); }
    const r = 92;
    if (amb) arc(cx, cy, r, -140, 140, '#2a2b30', 2);
    else {
      arc(cx, cy, r, -140, 140, T, 9);
      arc(cx, cy, r, 93.3, 140, '#4a1a18', 9, 'butt');
      if (mode === 'ride') arc(cx, cy, r, -140, -140 + 280 * 6200 / 12000, V, 9);
    }
    // Ticks every 1,000 rpm; numerals 2 to 10 only, so the bottom corners stay clear.
    for (let k = 0; k <= 12; k++) {
      const d = -140 + 280 * k / 12, big = k % 2 === 0;
      const [a, b] = pt(cx, cy, r - 8, d), [c2, e] = pt(cx, cy, r - (big ? 15 : 11), d);
      if (!amb || big) el('line', { x1: a, y1: b, x2: c2, y2: e, stroke: k >= 10 ? R : (amb ? '#55565c' : '#5b5d64'), 'stroke-width': big ? 2 : 1 });
      if (big && !amb && k > 0 && k < 12) { const [nx, ny] = pt(cx, cy, r - 24, d); txt(nx, ny + 4, k, 11, k >= 10 ? R : T3, 500); }
    }
    txt(cx, cy - 42, 'TUE 20', 11, amb ? '#6b6d74' : T3, 500);
    txt(cx, cy + 12, '10:08', 46, amb ? '#d6d7da' : '#fff', amb ? 400 : 500);
    if (mode === 'ride') {
      txt(cx - 6, cy + 39, '62', 20, '#fff', 500, 'end');
      txt(cx - 6, cy + 51, 'km/h', 11, T3, 400, 'end');
      el('rect', { x: cx + 4, y: cy + 23, width: 30, height: 30, rx: 7, fill: 'none', stroke: V, 'stroke-width': 2 });
      txt(cx + 19, cy + 45, '3', 19, V, 500);
    } else if (mode === 'park') {
      el('rect', { x: cx - 15, y: cy + 23, width: 30, height: 30, rx: 7, fill: 'none', stroke: '#3a3b40', 'stroke-width': 2 });
      txt(cx, cy + 45, 'P', 19, '#5b5d64', 500);
    }
    // Always-on has no gear: the face only redraws once a minute there, so it would be wrong.
    const fy = cy + 74, fc = amb ? '#6b6d74' : T2;
    pump(cx - 36, fy - 4, fc);
    txt(cx - 26, fy, mode === 'ride' ? '35%  118 km' : '36%  122 km', 11, fc, 400, 'start');
    txt(cx, cy + 138, label, 13, 'var(--label, #8E929B)');
  }

  face(120, 135, 'ride', 'Riding');
  face(350, 135, 'park', 'Parked');
  face(580, 135, 'ambient', 'Always-on');

  // Sequential sweep: a soft front runs from the centre to the bezel, the lit part trails it,
  // then the whole side fades out. About 1.5 flashes a second, like the bike's own indicators.
  let mode = 'hazard';
  window.setIndicator = m => { mode = m; };
  const PERIOD = 680;
  const smooth = x => x <= 0 ? 0 : x >= 1 ? 1 : x * x * (3 - 2 * x);
  function frame(t) {
    const p = (t % PERIOD) / PERIOD;
    const front = smooth(p / 0.55) * 1.25;
    const fade = 1 - smooth((p - 0.6) / 0.4);
    for (const g of glows) {
      const on = mode === 'hazard' || (mode === 'right' && g.side > 0) || (mode === 'left' && g.side < 0);
      g.stops.forEach((st, i) => {
        const x = i / 10;
        const lit = smooth((front - x) / 0.35);
        const edge = Math.pow(x, 1.8);   // strongest at the bezel, clear over the time
        st.setAttribute('stop-opacity', on ? (lit * edge * fade * 0.95).toFixed(3) : 0);
      });
    }
    requestAnimationFrame(frame);
  }
  requestAnimationFrame(frame);
})();

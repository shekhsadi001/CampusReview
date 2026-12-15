/* CampusReview - charts drawn with plain canvas + DOM (no chart library).
   Markup:  <div class="chart" data-chart='{"type":"bars","labels":[...],"values":[...],"max":100,"suffix":"%"}'></div>
            <div class="chart" data-chart='{"type":"stacked","labels":[...],"a":[...],"b":[...]}'></div>    submitted vs pending
            <div class="chart" data-chart='{"type":"donut","parts":[{"label":"Active","value":3,"color":"#137a4b"}]}'></div>
   Use:     CR.charts(rootElement)  after new HTML was added. */
(function () {
  'use strict';
  var CR = window.CR = window.CR || {};
  var COLORS = ['#2446a8', '#137a4b', '#c27c0e', '#b42318', '#6941c6', '#0e7490'];

  function el(tag, cls, text) {
    var e = document.createElement(tag);
    if (cls) e.className = cls;
    if (text !== undefined) e.textContent = text;
    return e;
  }

  // Horizontal bars made of <progress> elements.
  function bars(root, d) {
    var max = d.max || Math.max.apply(null, d.values.concat([1]));
    d.labels.forEach(function (label, i) {
      var row = el('div', 'barrow');
      row.appendChild(el('span', '', label));
      var p = el('progress');
      p.max = max; p.value = d.values[i];
      p.setAttribute('aria-label', label + ': ' + d.values[i] + (d.suffix || ''));
      row.appendChild(p);
      row.appendChild(el('span', 'val', d.values[i] + (d.suffix || '')));
      root.appendChild(row);
    });
  }

  function canvas(root, w, h) {
    var c = document.createElement('canvas');
    var ratio = window.devicePixelRatio || 1;
    c.width = w * ratio; c.height = h * ratio;
    c.style.width = '100%'; c.style.maxWidth = w + 'px';
    var ctx = c.getContext('2d');
    ctx.scale(ratio, ratio);
    root.appendChild(c);
    return ctx;
  }

  // Vertical stacked columns: submitted (green) + pending (amber) per label.
  function stacked(root, d) {
    var W = 400, H = 220, pad = 30, ctx = canvas(root, W, H);
    var n = d.labels.length;
    var totals = d.labels.map(function (_, i) { return d.a[i] + d.b[i]; });
    var max = Math.max.apply(null, totals.concat([1]));
    var slot = (W - pad * 2) / Math.max(n, 1), bw = Math.min(44, slot * 0.6);
    ctx.font = '11px system-ui, sans-serif';
    ctx.strokeStyle = '#e3e8f1'; ctx.fillStyle = '#667085';
    for (var g = 0; g <= 4; g++) {
      var y = H - 34 - (H - 60) * g / 4;
      ctx.beginPath(); ctx.moveTo(pad, y); ctx.lineTo(W - 8, y); ctx.stroke();
      ctx.fillText(String(Math.round(max * g / 4)), 4, y + 3);
    }
    d.labels.forEach(function (label, i) {
      var x = pad + slot * i + (slot - bw) / 2;
      var hA = (H - 60) * d.a[i] / max, hB = (H - 60) * d.b[i] / max;
      ctx.fillStyle = '#137a4b'; ctx.fillRect(x, H - 34 - hA, bw, hA);
      ctx.fillStyle = '#e8a93a'; ctx.fillRect(x, H - 34 - hA - hB, bw, hB);
      ctx.fillStyle = '#344054';
      var t = label.length > 10 ? label.slice(0, 9) + '…' : label;
      ctx.fillText(t, x + bw / 2 - ctx.measureText(t).width / 2, H - 18);
    });
    var lg = el('div', 'legend');
    [['#137a4b', 'Submitted'], ['#e8a93a', 'Pending']].forEach(function (p) {
      var s = el('span'); var i = el('i'); i.style.background = p[0]; s.appendChild(i); s.appendChild(document.createTextNode(p[1])); lg.appendChild(s);
    });
    root.appendChild(lg);
  }

  function donut(root, d) {
    var S = 180, ctx = canvas(root, S, S), total = 0;
    d.parts.forEach(function (p) { total += p.value; });
    var cx = S / 2, cy = S / 2, r = 70, start = -Math.PI / 2;
    if (total === 0) { ctx.strokeStyle = '#e3e8f1'; ctx.lineWidth = 26; ctx.beginPath(); ctx.arc(cx, cy, r, 0, 7); ctx.stroke(); }
    d.parts.forEach(function (p, i) {
      if (!p.value) return;
      var ang = Math.PI * 2 * p.value / total;
      ctx.beginPath(); ctx.strokeStyle = p.color || COLORS[i % COLORS.length]; ctx.lineWidth = 26;
      ctx.arc(cx, cy, r, start, start + ang); ctx.stroke(); start += ang;
    });
    ctx.fillStyle = '#1c2434'; ctx.font = 'bold 26px system-ui, sans-serif'; ctx.textAlign = 'center';
    ctx.fillText(d.center !== undefined ? d.center : String(total), cx, cy + 4);
    ctx.font = '11px system-ui, sans-serif'; ctx.fillStyle = '#667085';
    if (d.caption) ctx.fillText(d.caption, cx, cy + 22);
    var lg = el('div', 'legend');
    d.parts.forEach(function (p, i) {
      var s = el('span'); var sw = el('i'); sw.style.background = p.color || COLORS[i % COLORS.length];
      s.appendChild(sw); s.appendChild(document.createTextNode(p.label + ': ' + p.value)); lg.appendChild(s);
    });
    root.appendChild(lg);
  }

  CR.charts = function (scope) {
    (scope || document).querySelectorAll('[data-chart]').forEach(function (root) {
      if (root.getAttribute('data-drawn')) return;
      var d;
      try { d = JSON.parse(root.getAttribute('data-chart')); } catch (e) { return; }
      root.textContent = '';
      root.setAttribute('data-drawn', '1');
      if (d.type === 'bars') bars(root, d);
      else if (d.type === 'stacked') stacked(root, d);
      else if (d.type === 'donut') donut(root, d);
    });
  };
})();

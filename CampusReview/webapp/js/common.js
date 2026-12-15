/* CampusReview - shared JavaScript (no libraries).
   The pages are plain HTML. This file talks to the Java backend with fetch() and
   provides small helpers used by every page:  window.CR  */
(function () {
  'use strict';
  var CR = window.CR = window.CR || { csrf: '', me: null };

  // ---------------------------------------------------------------- small helpers
  /** Escape text before it is put into HTML (stops XSS). */
  CR.esc = function (v) {
    return String(v === null || v === undefined ? '' : v).replace(/[&<>"']/g, function (c) {
      return { '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c];
    });
  };
  CR.when = function (ts) { return ts ? String(ts).slice(0, 16) : ''; };

  CR.badge = function (state) {
    var s = String(state || '');
    var cls = 'badge-amber';
    if (['ACTIVE', 'AVAILABLE', 'SUBMITTED', 'COMPLETED', 'SENT'].indexOf(s) >= 0) cls = 'badge-green';
    else if (['EXPIRED', 'FAILED'].indexOf(s) >= 0) cls = 'badge-red';
    else if (['DRAFT', 'INACTIVE'].indexOf(s) >= 0) cls = 'badge-gray';
    var label = s ? s.charAt(0) + s.slice(1).toLowerCase() : '';
    return '<span class="badge ' + cls + '">' + CR.esc(label) + '</span>';
  };

  // ---------------------------------------------------------------- talking to the backend
  function toParams(obj) {
    var p = new URLSearchParams();
    Object.keys(obj || {}).forEach(function (k) {
      var v = obj[k];
      if (Array.isArray(v)) v.forEach(function (x) { p.append(k, x); });
      else if (v !== undefined && v !== null) p.append(k, v);
    });
    return p;
  }

  function request(url, options) {
    options.credentials = 'same-origin';
    return fetch(url, options).then(function (r) {
      return r.text().then(function (text) {
        var j;
        try { j = JSON.parse(text); } catch (e) { j = { ok: false, error: 'Server error (' + r.status + ').' }; }
        j.status = r.status;
        if (r.status === 401 && !CR.publicPage) { location.href = 'login.html'; }
        return j;
      });
    }).catch(function () {
      return { ok: false, error: 'Cannot reach the server. Is it running?', status: 0 };
    });
  }

  /** GET endpoint?a=...  -> Promise of the JSON answer */
  CR.get = function (endpoint, params) {
    return request(endpoint + '?' + toParams(params).toString(), { method: 'GET', headers: { 'Accept': 'application/json' } });
  };

  /** POST (form encoded) with the CSRF token added. Values may be arrays. */
  CR.post = function (endpoint, params) {
    return (CR.ready || Promise.resolve()).then(function () {
      var p = toParams(params);
      p.set('_csrf', CR.csrf);
      return request(endpoint, {
        method: 'POST',
        headers: { 'Content-Type': 'application/x-www-form-urlencoded', 'Accept': 'application/json' },
        body: p.toString()
      });
    });
  };

  /** Read a <form> into {name: value | [values]} (unchecked checkboxes are simply absent). */
  CR.formParams = function (form) {
    var out = {};
    new FormData(form).forEach(function (v, k) {
      if (out[k] === undefined) out[k] = v;
      else if (Array.isArray(out[k])) out[k].push(v);
      else out[k] = [out[k], v];
    });
    return out;
  };

  // ---------------------------------------------------------------- messages
  CR.flash = function (type, message) {
    var box = document.getElementById('flash');
    if (!box) return;
    var cls = type === 'error' ? 'alert-error' : type === 'success' ? 'alert-success' : 'alert-info';
    box.innerHTML = '<div class="alert ' + cls + '" role="alert">' + CR.esc(message) + '</div>';
    window.scrollTo(0, 0);
  };
  CR.clearFlash = function () {
    var box = document.getElementById('flash');
    if (box) box.innerHTML = '';
  };

  // ---------------------------------------------------------------- page start
  function renderUserbox() {
    var box = document.getElementById('userbox');
    if (!box || !CR.me) return;
    var role = CR.me.role === 'DEPARTMENT_HEAD' ? 'Department Head' : 'Student ' + CR.me.studentId;
    var label = CR.me.role === 'DEPARTMENT_HEAD' && CR.me.name === 'Department Head' ? 'Department Head' : CR.me.name + ' (' + role + ')';
    box.innerHTML = '<span class="who">' + CR.esc(label) + '</span>' +
      '<button type="button" class="btn btn-ghost btn-sm" id="logoutBtn">Log out</button>';
    document.getElementById('logoutBtn').addEventListener('click', function () {
      CR.post('api/auth.jsp', { a: 'logout' }).then(function () { location.href = 'login.html'; });
    });
  }

  function initMenu() {
    var menu = document.getElementById('menuBtn');
    var side = document.getElementById('sideNav');
    if (!menu || !side) return;
    menu.addEventListener('click', function () {
      var open = side.classList.toggle('open');
      menu.setAttribute('aria-expanded', open ? 'true' : 'false');
    });
    side.addEventListener('click', function (ev) {
      if (ev.target.closest('a')) { side.classList.remove('open'); menu.setAttribute('aria-expanded', 'false'); CR.clearFlash(); }
    });
  }

  /** Reload "who is logged in" (after a profile change). */
  CR.refreshMe = function () {
    return CR.get('api/auth.jsp', { a: 'me' }).then(function (r) {
      if (r.ok) { CR.csrf = r.csrf; CR.me = r.user; renderUserbox(); }
      return CR.me;
    });
  };

  /**
   * Every page calls CR.start() first.
   *   role: 'DEPARTMENT_HEAD' | 'STUDENT' -> must be logged in with that role (else we go to the login page)
   *   no role                             -> public page (login, register, home)
   * Resolves with the user (or null).
   */
  CR.start = function (role) {
    CR.publicPage = !role;
    var p = CR.get('api/auth.jsp', { a: 'me' }).then(function (r) {
      if (!r.ok) {
        var target = document.getElementById('view') || document.querySelector('main') || document.body;
        target.innerHTML = '<div class="container"><div class="alert alert-error" role="alert">' + CR.esc(r.error) + '</div></div>';
        return Promise.reject(new Error(r.error));
      }
      CR.csrf = r.csrf;
      CR.me = r.user;
      if (role) {
        if (!CR.me) { location.href = 'login.html'; return Promise.reject(new Error('login')); }
        if (CR.me.role !== role) { location.href = CR.me.home; return Promise.reject(new Error('role')); }
      }
      renderUserbox();
      initMenu();
      return CR.me;
    });
    CR.ready = p.catch(function () { });   // POSTs wait for the CSRF token to arrive
    return p;
  };

  // ---------------------------------------------------------------- widgets inside dynamic HTML
  /** Call after putting new HTML on the page (tabs, charts, teacher dropdown, option boxes ...). */
  CR.widgets = function (root) {
    root = root || document;

    // option box only for question types that need options
    root.querySelectorAll('select[data-qtype]').forEach(function (sel) {
      var box = document.getElementById(sel.getAttribute('data-qtype'));
      if (!box) return;
      function update() {
        var needs = ['MULTIPLE_CHOICE', 'RADIO', 'CHECKBOX'].indexOf(sel.value) >= 0;
        box.classList.toggle('hidden', !needs);
      }
      sel.addEventListener('change', update);
      update();
    });

    // dynamic teacher dropdown: choose a teacher, press Add, it becomes a removable chip
    root.querySelectorAll('[data-teacher-picker]').forEach(function (picker) {
      var select = picker.querySelector('select');
      var addBtn = picker.querySelector('[data-add]');
      var chips = picker.querySelector('.chips');
      var field = picker.getAttribute('data-field') || 'teacher_ids';

      function has(id) { return !!chips.querySelector('input[value="' + id + '"]'); }
      function refresh() {
        Array.prototype.forEach.call(select.options, function (o) { if (o.value) o.disabled = has(o.value); });
        select.value = '';
      }
      function add(id, label) {
        if (!id || has(id)) return;
        var chip = document.createElement('span');
        chip.className = 'chip';
        chip.appendChild(document.createTextNode(label));
        var hidden = document.createElement('input');
        hidden.type = 'hidden'; hidden.name = field; hidden.value = id;
        var x = document.createElement('button');
        x.type = 'button'; x.setAttribute('aria-label', 'Remove ' + label); x.textContent = '×';
        x.addEventListener('click', function () { chip.remove(); refresh(); });
        chip.appendChild(hidden); chip.appendChild(x);
        chips.appendChild(chip);
        refresh();
      }
      addBtn.addEventListener('click', function () {
        var opt = select.options[select.selectedIndex];
        if (opt && opt.value) add(opt.value, opt.getAttribute('data-label') || opt.text);
      });
      (picker.getAttribute('data-selected') || '').split(',').forEach(function (id) {
        id = id.trim();
        if (!id) return;
        var opt = select.querySelector('option[value="' + id + '"]');
        if (opt) add(id, opt.getAttribute('data-label') || opt.text);
      });
      refresh();
    });

    // tab buttons that show one panel at a time
    root.querySelectorAll('[data-tabs]').forEach(function (group) {
      var buttons = group.querySelectorAll('[data-tab]');
      var name = group.getAttribute('data-tabs');
      buttons.forEach(function (b) {
        b.addEventListener('click', function () {
          buttons.forEach(function (x) { x.classList.toggle('active', x === b); });
          root.querySelectorAll('[data-panel]').forEach(function (p) {
            if (p.getAttribute('data-group') === name) p.classList.toggle('hidden', p.getAttribute('data-panel') !== b.getAttribute('data-tab'));
          });
        });
      });
    });

    // progress bars get their number from data-value
    root.querySelectorAll('progress[data-value]').forEach(function (el) {
      el.value = parseFloat(el.getAttribute('data-value')) || 0;
    });

    if (CR.charts) CR.charts(root);
  };
})();

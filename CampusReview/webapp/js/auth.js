/* CampusReview - home, login and registration pages. */
(function () {
  'use strict';
  var CR = window.CR;
  var page = document.body.getAttribute('data-page');

  function busy(btn, on) { if (btn) btn.disabled = on; }

  // ------------------------------------------------------------ home page
  function initIndex() {
    CR.start().then(function (me) { if (me) location.href = me.home; }).catch(function () { });
  }

  // ------------------------------------------------------------ login (normal and personal link)
  function initLogin() {
    var token = new URLSearchParams(location.search).get('t') || '';
    var form = document.getElementById('loginForm');
    var info = { personal: false };

    CR.start().then(function (me) {
      var infoPromise = token ? CR.get('api/auth.jsp', { a: 'linkinfo', t: token }) : Promise.resolve({ ok: true, personal: false });
      return infoPromise.then(function (i) {
        info = i;
        if (me) {   // already logged in
          if (info.personal && me.studentId === info.studentId) location.href = 'review.html?form=' + info.formId;
          else location.href = me.home;
          return;
        }
        if (info.personal) {
          document.getElementById('loginTitle').textContent = 'Your personal link';
          var f = document.getElementById('linkForm');
          f.innerHTML = 'Evaluation: <strong>' + CR.esc(info.formTitle) + '</strong>';
          f.classList.remove('hidden');
          document.getElementById('linkNote').classList.remove('hidden');
          document.getElementById('sid').value = info.studentId;       // locked field
          document.getElementById('sidField').classList.remove('hidden');
          document.getElementById('emailField').classList.add('hidden');
          document.getElementById('email').disabled = true;
          document.getElementById('registerNote').classList.add('hidden');
        } else if (info.message) {
          CR.flash('error', info.message);
        }
      });
    }).catch(function () { });

    form.addEventListener('submit', function (ev) {
      ev.preventDefault();
      var btn = document.getElementById('loginBtn');
      busy(btn, true);
      var params = { a: 'login', password: document.getElementById('password').value };
      if (info.personal) params.t = token; else params.email = document.getElementById('email').value;
      CR.post('api/auth.jsp', params).then(function (r) {
        if (r.ok) { location.href = r.redirect; return; }
        CR.flash('error', r.error);
        document.getElementById('password').value = '';
        busy(btn, false);
        if (r.status === 403) CR.refreshMe();     // page was old: get a fresh token
      });
    });
  }

  // ------------------------------------------------------------ registration + e-mail verification
  function initRegister() {
    var verify = new URLSearchParams(location.search).get('verify') || '';
    CR.start().then(function (me) {
      if (me) { location.href = me.home; return; }
      if (verify) {
        document.getElementById('registerArea').classList.add('hidden');
        CR.post('api/auth.jsp', { a: 'verify', token: verify }).then(function (r) {
          CR.flash(r.ok ? 'success' : 'error', r.ok ? r.message : r.error);
          if (!r.ok) document.getElementById('registerArea').classList.remove('hidden');
        });
      }
    }).catch(function () { });

    function wire(id, action, after) {
      var f = document.getElementById(id);
      f.addEventListener('submit', function (ev) {
        ev.preventDefault();
        var btn = f.querySelector('button[type=submit]');
        busy(btn, true);
        var params = CR.formParams(f);
        params.a = action;
        CR.post('api/auth.jsp', params).then(function (r) {
          if (r.ok) { CR.flash('success', r.message); if (after) after(); }
          else { CR.flash('error', r.error); busy(btn, false); }
          if (r.ok) busy(btn, false);
        });
      });
    }
    wire('registerForm', 'register', function () { document.getElementById('registerArea').classList.add('hidden'); });
    wire('resendForm', 'resend');
  }

  // ------------------------------------------------------------ forgot / reset password
  function initForgot() {
    var token = new URLSearchParams(location.search).get('reset') || '';
    var ask = document.getElementById('forgotForm'), set = document.getElementById('resetForm');
    CR.start().then(function (me) { if (me) location.href = me.home; }).catch(function () { });
    if (token) {
      ask.classList.add('hidden'); set.classList.remove('hidden');
      document.getElementById('forgotTitle').textContent = 'Choose a new password';
    }
    ask.addEventListener('submit', function (ev) {
      ev.preventDefault();
      var btn = ask.querySelector('button[type=submit]'); busy(btn, true);
      CR.post('api/auth.jsp', { a: 'forgot', email: document.getElementById('email').value }).then(function (r) {
        CR.flash(r.ok ? 'success' : 'error', r.ok ? r.message : r.error); busy(btn, false);
      });
    });
    set.addEventListener('submit', function (ev) {
      ev.preventDefault();
      var btn = set.querySelector('button[type=submit]'); busy(btn, true);
      CR.post('api/auth.jsp', { a: 'reset', token: token, password: document.getElementById('password').value }).then(function (r) {
        if (r.ok) { CR.flash('success', r.message); set.classList.add('hidden'); }
        else { CR.flash('error', r.error); busy(btn, false); }
      });
    });
  }

  if (page === 'index') initIndex();
  else if (page === 'login') initLogin();
  else if (page === 'register') initRegister();
  else if (page === 'forgot') initForgot();
})();

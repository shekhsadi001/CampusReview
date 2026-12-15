/* CampusReview - evaluation form: built from JSON, one tab per teacher, progress, validation. */
(function () {
  'use strict';
  var CR = window.CR;
  var view = document.getElementById('view');
  var formId = parseInt(new URLSearchParams(location.search).get('form'), 10) || 0;
  var data = null, dirty = false;

  function field(t, q) { return 'a_' + t.id + '_' + q.id; }

  function questionHtml(t, q) {
    var name = field(t, q), id = name;
    var html = '<div class="question" data-required="' + (q.required ? '1' : '0') + '"><div class="qtext">' + CR.esc(q.text) +
      (q.required ? '<span class="req" title="Required">*</span>' : '') + '</div>';
    var opts = q.options && q.options.length ? q.options : (q.type === 'YES_NO' ? ['Yes', 'No'] : []);
    switch (q.type) {
      case 'SHORT_TEXT':
        html += '<input type="text" name="' + name + '" maxlength="200" aria-label="Answer">'; break;
      case 'LONG_TEXT':
        html += '<textarea name="' + name + '" maxlength="2000" aria-label="Answer"></textarea>'; break;
      case 'RATING':
        html += '<div class="rating" role="radiogroup">';
        for (var i = 1; i <= 5; i++) {
          html += '<label><input type="radio" name="' + name + '" value="' + i + '"><span>' + i + '<small>' +
            ['Poor', 'Fair', 'Good', 'Very good', 'Excellent'][i - 1] + '</small></span></label>';
        }
        html += '</div>'; break;
      case 'MULTIPLE_CHOICE':
        html += '<select name="' + name + '" aria-label="Choose"><option value="">-- choose --</option>' +
          opts.map(function (o) { return '<option>' + CR.esc(o) + '</option>'; }).join('') + '</select>'; break;
      case 'CHECKBOX':
        html += opts.map(function (o) { return '<label class="choice"><input type="checkbox" name="' + name + '" value="' + CR.esc(o) + '"> ' + CR.esc(o) + '</label>'; }).join(''); break;
      default: // RADIO, YES_NO
        html += opts.map(function (o) { return '<label class="choice"><input type="radio" name="' + name + '" value="' + CR.esc(o) + '"> ' + CR.esc(o) + '</label>'; }).join('');
    }
    return html + '</div>';
  }

  function answerText(v) {
    if (v === undefined || v === null || v === '') return '<span class="muted">(no answer)</span>';
    return CR.esc(Array.isArray(v) ? v.join(', ') : v);
  }

  function header() {
    return '<p><a href="student.html">&larr; My evaluations</a></p><h1>' + CR.esc(data.title) + '</h1>' +
      (data.description ? '<p class="muted">' + CR.esc(data.description) + '</p>' : '');
  }

  // ----------------------------------------------------------------- read-only view of an old submission
  function renderView() {
    var html = header() + '<div class="notice">You have already submitted this evaluation. Your answers are shown below and cannot be changed.</div>';
    data.teachers.forEach(function (t, i) {
      var ans = (data.previous && data.previous[i] && data.previous[i].answers) || {};
      html += '<div class="card"><h2>' + CR.esc(t.name) + '</h2><p class="small muted">' + CR.esc(t.designation) + '</p>';
      data.questions.forEach(function (q, n) {
        html += '<div class="question"><div class="qtext">' + (n + 1) + '. ' + CR.esc(q.text) + '</div><p class="answer-box">' + answerText(ans[String(q.id)]) + '</p></div>';
      });
      html += '</div>';
    });
    view.innerHTML = html;
  }

  // ----------------------------------------------------------------- form to answer
  function renderForm() {
    var html = header() + '<p class="small muted">Deadline: ' + CR.esc(CR.when(data.deadline)) +
      '. Your answers are anonymous: the Department Head can see that you took part, but not what you wrote.</p>' +
      '<div class="progressbar"><progress id="progressBar" value="0" max="1"></progress><div class="small muted" id="progressLabel"></div></div>' +
      '<div class="tabs" id="teacherTabs">' + data.teachers.map(function (t) {
        return '<button type="button" class="tab" data-teacher-tab="' + t.id + '" data-name="' + CR.esc(t.name) + '">' + CR.esc(t.name) + '</button>';
      }).join('') + '</div><form id="reviewForm" novalidate>';
    data.teachers.forEach(function (t, i) {
      html += '<div class="card hidden" data-teacher-panel="' + t.id + '"><h2>' + CR.esc(t.name) + '</h2><p class="small muted">' +
        CR.esc(t.designation) + (t.department ? ' &middot; ' + CR.esc(t.department) : '') + '</p>' +
        data.questions.map(function (q) { return questionHtml(t, q); }).join('') +
        '<div class="actions mt">' + (i < data.teachers.length - 1
          ? '<button type="button" class="btn btn-light" data-goto="' + data.teachers[i + 1].id + '">Next teacher &rarr;</button>' : '') + '</div></div>';
    });
    html += '<button class="btn" type="submit" id="submitBtn">Submit evaluation</button></form>';
    view.innerHTML = html;
    wire();
  }

  function wire() {
    var form = document.getElementById('reviewForm');
    var panels = form.querySelectorAll('[data-teacher-panel]');
    var tabs = document.querySelectorAll('[data-teacher-tab]');
    var bar = document.getElementById('progressBar');
    var label = document.getElementById('progressLabel');

    function show(id) {
      panels.forEach(function (p) { p.classList.toggle('hidden', p.getAttribute('data-teacher-panel') !== id); });
      tabs.forEach(function (t) { t.classList.toggle('active', t.getAttribute('data-teacher-tab') === id); });
      window.scrollTo(0, 0);
    }
    tabs.forEach(function (t) { t.addEventListener('click', function () { show(t.getAttribute('data-teacher-tab')); }); });
    form.querySelectorAll('[data-goto]').forEach(function (b) { b.addEventListener('click', function () { show(b.getAttribute('data-goto')); }); });
    if (tabs.length) show(tabs[0].getAttribute('data-teacher-tab'));

    function answered(q) {
      if (q.querySelector('input[type=radio]')) return !!q.querySelector('input[type=radio]:checked');
      if (q.querySelector('input[type=checkbox]')) return !!q.querySelector('input[type=checkbox]:checked');
      var f = q.querySelector('select, textarea, input[type=text]');
      return !!(f && f.value.trim());
    }
    function update() {
      var all = form.querySelectorAll('.question[data-required="1"]'), done = 0;
      all.forEach(function (q) { if (answered(q)) { done++; q.classList.remove('missing'); } });
      bar.max = Math.max(all.length, 1); bar.value = done;
      label.textContent = done + ' of ' + all.length + ' required answers completed';
      panels.forEach(function (p) {
        var ok = true;
        p.querySelectorAll('.question[data-required="1"]').forEach(function (q) { if (!answered(q)) ok = false; });
        tabs.forEach(function (t) {
          if (t.getAttribute('data-teacher-tab') === p.getAttribute('data-teacher-panel')) t.textContent = t.getAttribute('data-name') + (ok ? ' ✓' : '');
        });
      });
    }
    form.addEventListener('input', function () { dirty = true; update(); });
    form.addEventListener('change', function () { dirty = true; update(); });

    form.querySelectorAll('textarea[maxlength], input[type=text][maxlength]').forEach(function (f) {
      var c = document.createElement('div'); c.className = 'hint right';
      f.parentNode.appendChild(c);
      function count() { c.textContent = f.value.length + ' / ' + f.getAttribute('maxlength'); }
      f.addEventListener('input', count); count();
    });

    form.addEventListener('submit', function (ev) {
      ev.preventDefault();
      var firstMissing = null;
      form.querySelectorAll('.question[data-required="1"]').forEach(function (q) {
        var ok = answered(q); q.classList.toggle('missing', !ok);
        if (!ok && !firstMissing) firstMissing = q;
      });
      if (firstMissing) {
        show(firstMissing.closest('[data-teacher-panel]').getAttribute('data-teacher-panel'));
        firstMissing.scrollIntoView({ block: 'center' });
        CR.flash('error', 'Please answer all required questions (marked with *).');
        return;
      }
      if (!window.confirm('Submit your evaluation? You cannot change it afterwards.')) return;
      var p = CR.formParams(form);
      p.a = 'submit'; p.form = formId;
      var btn = document.getElementById('submitBtn'); btn.disabled = true;
      CR.post('api/student.jsp', p).then(function (r) {
        if (r.ok) { dirty = false; location.href = 'student.html#dashboard'; }
        else { CR.flash('error', r.error); btn.disabled = false; }
      });
    });
    update();
  }

  window.addEventListener('beforeunload', function (ev) { if (dirty) { ev.preventDefault(); ev.returnValue = ''; } });

  CR.start('STUDENT').then(function () {
    if (!formId) { view.innerHTML = '<div class="alert alert-error">No form selected. <a href="student.html">Go back</a></div>'; return; }
    return CR.get('api/student.jsp', { a: 'form', form: formId }).then(function (r) {
      if (!r.ok) { view.innerHTML = '<p><a href="student.html">&larr; My evaluations</a></p><div class="alert alert-error" role="alert">' + CR.esc(r.error) + '</div>'; return; }
      data = r;
      if (r.mode === 'view') renderView(); else renderForm();
    });
  }).catch(function () { });
})();

/* CampusReview - Department Head area. One HTML page, views are drawn by JavaScript from JSON.
   Routes (after the #):  dashboard | teachers | batches[/id] | forms[/new|/id] | results[/id] | profile */
(function () {
  'use strict';
  var CR = window.CR;
  var view = document.getElementById('view');
  var esc = CR.esc;
  var state = { editTeacher: 0, editQ: 0, editBatch: false };
  var API = 'api/head.jsp';

  function on(v) { return v === 1 || v === '1' || v === true || v === 'true'; }
  function opt(value, label, sel) { return '<option value="' + esc(value) + '"' + (sel ? ' selected' : '') + '>' + esc(label) + '</option>'; }
  function hidden(name, value) { return '<input type="hidden" name="' + name + '" value="' + esc(value) + '">'; }
  function actForm(act, inner, extraAttr) {
    return '<form data-act="' + act + '" ' + (extraAttr || '') + '>' + inner + '</form>';
  }
  function miniBtn(act, fields, label, cls, confirmMsg) {
    var h = '';
    Object.keys(fields).forEach(function (k) { h += hidden(k, fields[k]); });
    return '<form class="inline" data-act="' + act + '"' + (confirmMsg ? ' data-confirm="' + esc(confirmMsg) + '"' : '') + '>' + h +
      '<button class="btn btn-sm ' + (cls || 'btn-light') + '" type="submit">' + esc(label) + '</button></form>';
  }
  function stat(n, label, cls) { return '<div class="stat ' + (cls || '') + '"><div class="num">' + esc(n) + '</div><div class="lbl">' + esc(label) + '</div></div>'; }
  function table(head, rows) {
    return '<div class="table-wrap"><table><thead><tr>' + head.map(function (h) { return '<th>' + h + '</th>'; }).join('') +
      '</tr></thead><tbody>' + rows.join('') + '</tbody></table></div>';
  }
  function empty(msg) { return '<p class="muted">' + esc(msg) + '</p>'; }
  function chart(obj) { return '<div class="chart" data-chart="' + esc(JSON.stringify(obj)) + '"></div>'; }

  // ============================================================== dashboard
  function dashboard(r) {
    var o = r.overview, html = '<h1>Dashboard</h1>';
    if (!r.smtp) html += '<div class="notice">SMTP is not configured, so emails are saved in <code>data/outbox</code> instead of being sent. See the README.</div>';
    html += '<div class="stats six">' + stat(o.activeForms, 'Active forms', 'good') + stat(o.scheduledForms, 'Scheduled', 'warn') + stat(o.expiredForms, 'Expired') +
      stat(o.draftForms, 'Drafts') + stat(o.students, 'Registered students', 'brand') + stat(o.queuedEmails, 'Emails in outbox', o.queuedEmails > 0 ? 'bad' : '') + '</div>';
    html += '<div class="grid-2"><div class="card"><h2>Participation per form</h2>';
    if (!r.summary.length) html += empty('No published forms yet.');
    else html += chart({ type: 'bars', labels: r.summary.map(function (s) { return s.title; }), values: r.summary.map(function (s) { return s.percent; }), max: 100, suffix: '%' });
    html += '</div><div class="card"><h2>Submitted vs pending</h2>';
    if (!r.summary.length) html += empty('Nothing to show yet.');
    else html += chart({ type: 'stacked', labels: r.summary.map(function (s) { return s.title; }), a: r.summary.map(function (s) { return s.submitted; }), b: r.summary.map(function (s) { return s.pending; }) });
    html += '</div></div><div class="card"><h2>Recent emails</h2>';
    if (!r.mails.length) html += empty('No emails yet.');
    else html += table(['When', 'To', 'Subject', 'Status', 'Tries'], r.mails.map(function (m) {
      return '<tr><td class="nowrap">' + esc(CR.when(m.created_at)) + '</td><td>' + esc(m.recipient) + '</td><td>' + esc(m.subject) + '</td><td>' + CR.badge(m.status) + '</td><td>' + esc(m.attempts) + '</td></tr>';
    }));
    view.innerHTML = html + '</div>';
  }

  // ============================================================== teachers
  function teacherForm(t) {
    t = t || {};
    return (t.id ? hidden('id', t.id) : '') +
      '<div class="form-grid two"><div class="field"><label>Name</label><input type="text" name="name" required maxlength="100" value="' + esc(t.name) + '"></div>' +
      '<div class="field"><label>Designation</label><input type="text" name="designation" maxlength="100" value="' + esc(t.designation) + '"></div>' +
      '<div class="field"><label>Department</label><input type="text" name="department" maxlength="100" value="' + esc(t.department) + '"></div>' +
      '<div class="field"><label>Email (optional)</label><input type="email" name="email" maxlength="254" value="' + esc(t.email) + '"></div></div>' +
      '<div class="actions"><button class="btn" type="submit">' + (t.id ? 'Save' : 'Add teacher') + '</button>' +
      (t.id ? '<button class="btn btn-light" type="button" data-cancel-edit="teacher">Cancel</button>' : '') + '</div>';
  }
  function teachers(r) {
    var html = '<h1>Teachers</h1><div class="card"><h2>Add a teacher</h2>' + actForm('teacher_add', teacherForm()) + '</div><div class="card"><h2>All teachers</h2>';
    if (!r.teachers.length) html += empty('No teachers yet.');
    else html += table(['Name', 'Designation', 'Department', 'Forms', 'Status', ''], r.teachers.map(function (t) {
      if (state.editTeacher === t.id) return '<tr><td colspan="6">' + actForm('teacher_update', teacherForm(t)) + '</td></tr>';
      var a = on(t.active);
      return '<tr><td>' + esc(t.name) + '</td><td>' + esc(t.designation) + '</td><td>' + esc(t.department) + '</td><td>' + esc(t.form_count) + '</td><td>' + CR.badge(a ? 'ACTIVE' : 'INACTIVE') + '</td>' +
        '<td class="actions-cell"><button class="btn btn-sm btn-light" type="button" data-edit-teacher="' + t.id + '">Edit</button> ' +
        miniBtn('teacher_toggle', { id: t.id, active: a ? 0 : 1 }, a ? 'Deactivate' : 'Activate') + '</td></tr>';
    }));
    view.innerHTML = html + '</div>';
  }

  // ============================================================== batches
  function batches(r) {
    var html = '<h1>Batches &amp; students</h1><div class="card"><h2>Create a batch</h2>' +
      actForm('batch_create', '<div class="form-grid two"><div class="field"><label>Batch name</label><input type="text" name="name" required maxlength="60"></div>' +
        '<div class="field"><label>Year</label><input type="number" name="year" min="1990" max="2100"></div></div><button class="btn" type="submit">Create batch</button>') +
      '</div><div class="card"><h2>All batches</h2>';
    if (!r.batches.length) html += empty('No batches yet.');
    else html += table(['Batch', 'Year', 'Approved', 'Registered', 'Status', ''], r.batches.map(function (b) {
      return '<tr><td>' + esc(b.name) + '</td><td>' + esc(b.year) + '</td><td>' + esc(b.approved_count) + '</td><td>' + esc(b.registered_count) + '</td><td>' +
        CR.badge(on(b.active) ? 'ACTIVE' : 'INACTIVE') + '</td><td><a class="btn btn-sm btn-light" href="#batches/' + b.id + '">Open</a></td></tr>';
    }));
    view.innerHTML = html + '</div>';
  }

  function batchDetail(r) {
    var b = r.batch, a = on(b.active);
    var html = '<p><a href="#batches">&larr; All batches</a></p><h1>' + esc(b.name) + ' ' + CR.badge(a ? 'ACTIVE' : 'INACTIVE') + '</h1>' +
      '<div class="card"><h2>Batch details</h2>' + actForm('batch_update', hidden('id', b.id) +
        '<div class="form-grid two"><div class="field"><label>Name</label><input type="text" name="name" required maxlength="60" value="' + esc(b.name) + '"></div>' +
        '<div class="field"><label>Year</label><input type="number" name="year" min="1990" max="2100" value="' + esc(b.year) + '"></div></div>' +
        '<div class="actions"><button class="btn" type="submit">Save</button></div>') +
      '<div class="actions mt">' + miniBtn('batch_toggle', { id: b.id, active: a ? 0 : 1 }, a ? 'Deactivate batch' : 'Activate batch') +
      miniBtn('batch_delete', { id: b.id }, 'Delete batch', 'btn-danger', 'Delete this batch? This only works for an empty batch.') + '</div></div>' +
      '<div class="card"><h2>Import students</h2><p class="small muted">One student per line: <code>StudentID,email</code>. Only imported students can register.</p>' +
      actForm('students_import', hidden('batch_id', b.id) + '<div class="field"><textarea name="csv" required placeholder="2021001,alice@example.com&#10;2021002,bob@example.com"></textarea></div><button class="btn" type="submit">Import</button>') +
      '</div><div class="card"><h2>Approved students (' + r.students.length + ')</h2>';
    if (!r.students.length) html += empty('No students imported yet.');
    else html += table(['Student ID', 'Email', 'Name', 'Registered', ''], r.students.map(function (s) {
      return '<tr><td>' + esc(s.student_id) + '</td><td>' + esc(s.email) + '</td><td>' + esc(s.full_name) + '</td><td>' + CR.badge(on(s.registered) ? 'ACTIVE' : 'PENDING') + '</td><td>' +
        miniBtn('student_remove', { id: s.id }, 'Remove', 'btn-danger', 'Remove this student from the approved list?') + '</td></tr>';
    }));
    view.innerHTML = html + '</div>';
  }

  // ============================================================== forms
  function forms(r) {
    var html = '<div class="card-head"><h1>Evaluation forms</h1><a class="btn" href="#forms/new">New form</a></div><div class="card">';
    if (!r.forms.length) html += empty('No forms yet.');
    else html += table(['Title', 'State', 'Deadline', 'Teachers', 'Batches', 'Questions', 'Submitted', ''], r.forms.map(function (f) {
      var go = f.state === 'DRAFT' ? '<a class="btn btn-sm btn-light" href="#forms/' + f.id + '">Edit</a>' :
        '<a class="btn btn-sm btn-light" href="#forms/' + f.id + '">' + (f.state === 'EXPIRED' ? 'Re-open' : 'Open') + '</a> <a class="btn btn-sm btn-light" href="#results/' + f.id + '">Results</a>';
      return '<tr><td>' + esc(f.title) + '</td><td>' + CR.badge(f.state) + '</td><td class="nowrap">' + esc(CR.when(f.deadline)) + '</td><td>' + esc(f.t_count) + '</td><td>' + esc(f.b_count) +
        '</td><td>' + esc(f.q_count) + '</td><td>' + esc(f.submitted) + '</td><td class="actions-cell">' + go + '</td></tr>';
    }));
    view.innerHTML = html + '</div>';
  }

  function questionRow(q, n, total, types) {
    if (state.editQ === q.id) return '<div class="qitem">' + questionForm('q_update', hidden('qid', q.id), q, types) + '</div>';
    var opts = (q.optionList || []).length ? '<ul class="opts">' + q.optionList.map(function (o) { return '<li>' + esc(o) + '</li>'; }).join('') + '</ul>' : '';
    var label = types.filter(function (t) { return t.value === q.qtype; }).map(function (t) { return t.label; })[0] || q.qtype;
    return '<div class="qitem"><div class="qhead"><div><span class="qno">' + n + '.</span> ' + esc(q.qtext) + (on(q.required) ? '<span class="req">*</span>' : '') +
      ' <span class="badge badge-gray">' + esc(label) + '</span></div><div class="actions">' +
      (n > 1 ? miniBtn('q_move', { qid: q.id, dir: -1 }, '↑', 'btn-light') : '') + (n < total ? miniBtn('q_move', { qid: q.id, dir: 1 }, '↓', 'btn-light') : '') +
      '<button type="button" class="btn btn-sm btn-light" data-edit-q="' + q.id + '">Edit</button>' +
      miniBtn('q_delete', { qid: q.id }, 'Delete', 'btn-danger', 'Delete this question?') + '</div></div>' + opts + '</div>';
  }
  function questionForm(act, idFields, q, types) {
    q = q || {};
    var uid = 'qo' + (q.id || 'new');
    return actForm(act, idFields + '<div class="form-grid two"><div class="field"><label>Question type</label><select name="qtype" data-qtype="' + uid + '">' +
      types.map(function (t) { return opt(t.value, t.label, t.value === q.qtype); }).join('') + '</select></div>' +
      '<div class="field"><label>Question text</label><input type="text" name="qtext" required maxlength="300" value="' + esc(q.qtext) + '"></div></div>' +
      '<div class="field hidden" id="' + uid + '"><label>Options (one per line)</label><textarea name="options">' + esc((q.optionList || []).join('\n')) + '</textarea></div>' +
      '<label class="check"><input type="checkbox" name="required" value="1"' + (q.id ? (on(q.required) ? ' checked' : '') : ' checked') + '> Required</label>' +
      '<div class="actions"><button class="btn" type="submit">' + (q.id ? 'Save question' : 'Add question') + '</button>' +
      (q.id ? '<button type="button" class="btn btn-light" data-cancel-edit="q">Cancel</button>' : '') + '</div>');
  }

  function formEditor(r, id) {
    var f = r.form, html = '<p><a href="#forms">&larr; All forms</a></p><h1>' + (f ? esc(f.title) + ' ' + CR.badge(f.state) : 'New evaluation form') + '</h1>';
    var selT = f ? f.teachers.map(function (t) { return t.id; }) : [], selB = f ? f.batches.map(function (b) { return String(b.id); }) : [];
    var teacherOptions = '<option value="">-- choose a teacher --</option>' + r.allTeachers.map(function (t) {
      return '<option value="' + esc(t.id) + '" data-label="' + esc(t.name) + '">' + esc(t.name) + (t.designation ? ' (' + esc(t.designation) + ')' : '') + '</option>';
    }).join('');
    html += '<div class="card"><h2>Details</h2>' + actForm('form_save', (f ? hidden('id', f.id) : '') +
      '<div class="field"><label>Title</label><input type="text" name="title" required maxlength="150" value="' + esc(f ? f.title : '') + '"></div>' +
      '<div class="field"><label>Description</label><textarea name="description" maxlength="1000">' + esc(f ? f.description : '') + '</textarea></div>' +
      '<div class="form-grid two"><div class="field"><label>Opens at</label><input type="datetime-local" name="opens_at" required value="' + esc(f ? f.opens_input : r.defaultOpens) + '"></div>' +
      '<div class="field"><label>Deadline</label><input type="datetime-local" name="deadline" required value="' + esc(f ? f.deadline_input : r.defaultDeadline) + '"></div></div>' +
      '<label class="check"><input type="checkbox" name="mandatory" value="1"' + (f && on(f.mandatory) ? ' checked' : '') + '> Mandatory</label>' +
      '<div class="field mt"><label>Teachers</label><div data-teacher-picker data-field="teacher_ids" data-selected="' + esc(selT.join(',')) + '">' +
      '<div class="picker"><select aria-label="Teacher">' + teacherOptions + '</select><button type="button" class="btn btn-light" data-add>Add</button></div><div class="chips"></div></div></div>' +
      '<div class="field"><label>Batches</label>' + (r.allBatches.length ? r.allBatches.map(function (b) {
        return '<label class="check"><input type="checkbox" name="batch_ids" value="' + esc(b.id) + '"' + (selB.indexOf(String(b.id)) >= 0 ? ' checked' : '') + '> ' + esc(b.name) + '</label>';
      }).join('') : '<p class="muted small">Create a batch first.</p>') + '</div>' +
      '<button class="btn" type="submit">' + (f ? 'Save details' : 'Create form') + '</button>', 'data-needs-teacher="1"') + '</div>';

    if (f) {
      var qs = f.questions || [];
      html += '<div class="card"><h2>Questions (' + qs.length + ')</h2><p class="small muted">The same questions are asked for every selected teacher.</p>' +
        (qs.length ? qs.map(function (q, i) { return questionRow(q, i + 1, qs.length, r.types); }).join('') : empty('No questions yet.')) +
        '<h3 class="mt">Add a question</h3>' + questionForm('q_add', hidden('form', f.id), null, r.types) + '</div>';
      if (f.state === 'EXPIRED') {
        html += '<div class="card"><h2>Re-open this form</h2><p class="small muted">The deadline has passed. Choose a new deadline to open the form again. ' +
          'Students who have <strong>not</strong> submitted get a new personal link by email; students who already submitted are not contacted. Reminders start again.</p>' +
          actForm('form_reopen', hidden('id', f.id) + '<div class="field"><label>New deadline</label><input type="datetime-local" name="deadline" required value="' + esc(r.defaultDeadline) + '"></div>' +
            '<button class="btn btn-ok" type="submit">Re-open and email pending students</button>', 'data-confirm="Re-open this form and email all students who have not submitted?"') + '</div>';
      }
      html += '<div class="card"><h2>Publish &amp; share</h2><div class="actions">';
      if (f.state === 'DRAFT') html += miniBtn('form_publish', { id: f.id }, 'Publish form', 'btn-ok', 'Publish this form? Students will receive their personal links by email.');
      else html += miniBtn('invites_send', { id: f.id }, 'Send missing invitations', 'btn-light') + '<a class="btn btn-sm btn-light" href="#results/' + f.id + '">Results</a>';
      html += miniBtn('form_delete', { id: f.id }, 'Delete form', 'btn-danger', 'Delete this form with all its participation records and anonymous responses?') + '</div></div>';
    }
    view.innerHTML = html;
  }

  // ============================================================== results
  function resultsList(r) {
    var html = '<h1>Results</h1><div class="card">';
    var pub = r.forms.filter(function (f) { return f.state !== 'DRAFT'; });
    if (!pub.length) html += empty('No published forms yet.');
    else html += table(['Form', 'State', 'Deadline', 'Submitted', ''], pub.map(function (f) {
      return '<tr><td>' + esc(f.title) + '</td><td>' + CR.badge(f.state) + '</td><td>' + esc(CR.when(f.deadline)) + '</td><td>' + esc(f.submitted) + '</td><td><a class="btn btn-sm btn-light" href="#results/' + f.id + '">Open</a></td></tr>';
    }));
    view.innerHTML = html + '</div>';
  }

  function teacherBlock(t) {
    var html = '<div class="card" data-panel="' + t.teacherId + '" data-group="rt"><h2>' + esc(t.name) + ' <span class="muted small">' + esc(t.designation) + '</span></h2>';
    if (t.hidden) return html + '<div class="notice">Only ' + esc(t.count) + ' response(s) so far. Results appear when at least ' + esc(t.min) + ' students have answered, so nobody can guess who wrote what.</div></div>';
    if (!t.count) return html + empty('No responses yet.') + '</div>';
    html += '<p><span class="big-score">' + (t.avgRating === null ? '-' : esc(t.avgRating)) + '</span> <span class="muted">average rating &middot; ' + esc(t.count) + ' responses</span></p>';
    html += chart({ type: 'bars', labels: ['1', '2', '3', '4', '5'], values: t.ratingDist, max: Math.max.apply(null, t.ratingDist.concat([1])) });
    t.questions.forEach(function (q) {
      html += '<div class="question"><div class="qtext">' + esc(q.text) + ' <span class="muted small">(' + esc(q.answered) + ' answered)</span></div>';
      if (q.texts) html += q.texts.length ? '<ul class="feedback-list">' + q.texts.map(function (x) { return '<li>' + esc(x) + '</li>'; }).join('') + '</ul>' : empty('No answers.');
      else if (q.type === 'RATING') html += '<p>Average: <strong>' + (q.avg === null ? '-' : esc(q.avg)) + '</strong></p>' + chart({ type: 'bars', labels: ['1', '2', '3', '4', '5'], values: q.dist, max: Math.max.apply(null, q.dist.concat([1])) });
      else { var keys = Object.keys(q.counts || {}); html += chart({ type: 'bars', labels: keys, values: keys.map(function (k) { return q.counts[k]; }), max: Math.max.apply(null, keys.map(function (k) { return q.counts[k]; }).concat([1])) }); }
      html += '</div>';
    });
    return html + '</div>';
  }

  function results(r) {
    var f = r.form, p = r.participation;
    var html = '<p><a href="#results">&larr; All results</a></p><h1>' + esc(f.title) + ' ' + CR.badge(f.state) + '</h1>' +
      '<div class="tabs" data-tabs="main"><button class="tab active" type="button" data-tab="part">Participation</button><button class="tab" type="button" data-tab="ans">Anonymous results</button></div>';
    html += '<div data-panel="part" data-group="main"><div class="stats">' + stat(p.assigned, 'Assigned', 'brand') + stat(p.submitted, 'Submitted', 'good') + stat(p.pending, 'Pending', 'warn') + '</div>' +
      '<div class="card"><div class="card-head"><h2>Participation: ' + esc(p.percent) + '%</h2><a class="btn btn-sm btn-light" href="' + API + '?a=export&amp;form=' + esc(f.id) + '">Download CSV</a></div>' +
      '<progress data-value="' + esc(p.percent) + '" max="100"></progress>';
    if (p.batches.length > 1) html += chart({ type: 'bars', labels: p.batches.map(function (b) { return b.name; }), values: p.batches.map(function (b) { return b.percent; }), max: 100, suffix: '%' });
    html += '</div><div class="card"><h2>Students</h2><p class="small muted">This list only shows who took part. It never shows answers.</p>' +
      table(['Student ID', 'Name', 'Batch', 'Status', 'Submitted', ''], p.students.map(function (s) {
        var act = r.canRelink && s.state === 'PENDING' ? miniBtn('link_regen', { form: f.id, student_id: s.student_id }, 'New link', 'btn-light', 'Revoke old links and email a new personal link to ' + s.student_id + '?') +
          miniBtn('link_revoke', { form: f.id, student_id: s.student_id }, 'Revoke', 'btn-light', 'Revoke the personal links of ' + s.student_id + '?') : '';
        return '<tr><td>' + esc(s.student_id) + '</td><td>' + esc(s.full_name) + '</td><td>' + esc(s.batch) + '</td><td>' + CR.badge(s.state) + '</td><td>' + esc(CR.when(s.submitted_at)) + '</td><td class="actions-cell">' + act + '</td></tr>';
      })) + '</div></div>';
    html += '<div data-panel="ans" data-group="main" class="hidden"><div class="notice">Anonymous results. Nothing here can be linked to a student.</div>' +
      (r.teachers.length ? r.teachers.map(teacherBlock).join('') : '<div class="card">' + empty('No teachers on this form.') + '</div>') + '</div>';
    view.innerHTML = html;
  }

  // ============================================================== profile
  function profile() {
    var me = CR.me;
    view.innerHTML = '<h1>My profile</h1><div class="grid-2"><div class="card"><h2>Details</h2>' +
      actForm('profile_update', '<div class="field"><label>Full name</label><input type="text" name="full_name" required maxlength="100" value="' + esc(me.name) + '"></div>' +
        '<div class="field"><label>Email</label><input type="email" name="email" required maxlength="254" value="' + esc(me.email) + '"></div><button class="btn" type="submit">Save</button>') +
      '</div><div class="card"><h2>Change password</h2>' +
      actForm('profile_password', '<div class="field"><label>Current password</label><input type="password" name="current" required autocomplete="current-password" maxlength="128"></div>' +
        '<div class="field"><label>New password</label><input type="password" name="next" required minlength="8" autocomplete="new-password" maxlength="128"><div class="hint">You will be logged out afterwards.</div></div>' +
        '<button class="btn" type="submit">Change password</button>') + '</div></div>';
  }

  // ============================================================== router
  var routing = 0;
  function route() {
    var parts = (location.hash || '#dashboard').slice(1).split('/');
    var name = parts[0] || 'dashboard', arg = parts[1] || '';
    var mine = ++routing;
    document.querySelectorAll('[data-nav]').forEach(function (a) { a.classList.toggle('active', a.getAttribute('data-nav') === name); });
    function draw(p, fn) {
      return p.then(function (r) {
        if (mine !== routing) return;                       // a newer click won
        if (!r.ok) { view.innerHTML = '<div class="alert alert-error" role="alert">' + esc(r.error) + '</div>'; return; }
        fn(r); CR.widgets(view);
      });
    }
    switch (name) {
      case 'teachers': return draw(CR.get(API, { a: 'teachers' }), teachers);
      case 'batches': return arg ? draw(CR.get(API, { a: 'batch', id: arg }), batchDetail) : draw(CR.get(API, { a: 'batches' }), batches);
      case 'forms': return arg ? draw(CR.get(API, { a: 'form', form: arg === 'new' ? 0 : arg }), function (r) { formEditor(r, arg); }) : draw(CR.get(API, { a: 'forms' }), forms);
      case 'results': return arg ? draw(CR.get(API, { a: 'results', form: arg }), results) : draw(CR.get(API, { a: 'forms' }), resultsList);
      case 'profile': profile(); return CR.widgets(view);
      default: return draw(CR.get(API, { a: 'overview' }), dashboard);
    }
  }

  // ============================================================== events (all delegated, no inline handlers)
  view.addEventListener('submit', function (ev) {
    var form = ev.target.closest('form[data-act]');
    if (!form) return;
    ev.preventDefault();
    var msg = form.getAttribute('data-confirm');
    if (msg && !window.confirm(msg)) return;
    if (form.hasAttribute('data-needs-teacher') && !form.querySelector('input[name="teacher_ids"]')) {
      CR.flash('error', 'Add at least one teacher to the form.'); return;
    }
    var params = CR.formParams(form);
    params.a = form.getAttribute('data-act');
    var btn = form.querySelector('button[type=submit]'); if (btn) btn.disabled = true;
    CR.post(API, params).then(function (r) {
      if (btn) btn.disabled = false;
      if (!r.ok) { CR.flash('error', r.error); return; }
      state.editTeacher = 0; state.editQ = 0;
      if (r.redirect) { location.href = r.redirect; return; }
      if (r.message) CR.flash(r.type || 'success', r.message); else CR.clearFlash();
      var keep = r.message;
      if (r.goto && location.hash !== r.goto) location.hash = r.goto; else route();
      if (keep) CR.flash(r.type || 'success', keep);
    });
  });

  view.addEventListener('click', function (ev) {
    var t = ev.target.closest('[data-edit-teacher],[data-edit-q],[data-cancel-edit]');
    if (!t) return;
    if (t.hasAttribute('data-edit-teacher')) state.editTeacher = parseInt(t.getAttribute('data-edit-teacher'), 10);
    else if (t.hasAttribute('data-edit-q')) state.editQ = parseInt(t.getAttribute('data-edit-q'), 10);
    else { state.editTeacher = 0; state.editQ = 0; }
    route();
  });

  CR.start('DEPARTMENT_HEAD').then(function () {
    window.addEventListener('hashchange', function () { state.editTeacher = 0; state.editQ = 0; route(); });
    route();
  }).catch(function () { });
})();

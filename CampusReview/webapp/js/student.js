/* CampusReview - student dashboard, history and password change. Plain JavaScript. */
(function () {
  'use strict';
  var CR = window.CR;
  var view = document.getElementById('view');

  var GROUPS = [
    ['AVAILABLE', 'Available now'],
    ['SCHEDULED', 'Opens later'],
    ['COMPLETED', 'Completed'],
    ['EXPIRED', 'Expired (not submitted)']
  ];

  function formCard(f) {
    var cat = f.category;
    var action = '';
    if (cat === 'AVAILABLE') action = '<a class="btn btn-sm" href="review.html?form=' + f.id + '">Start evaluation</a>';
    else if (cat === 'COMPLETED') action = '<a class="btn btn-sm btn-light" href="review.html?form=' + f.id + '">View my answers</a>';
    var mand = (f.mandatory === 1 || f.mandatory === '1' || f.mandatory === true) ? ' <span class="badge badge-amber">Mandatory</span>' : '';
    var meta = cat === 'SCHEDULED' ? 'Opens ' + CR.when(f.opens_at) : 'Deadline ' + CR.when(f.deadline);
    if (cat === 'COMPLETED') meta = 'Submitted ' + CR.when(f.submitted_at);
    return '<div class="card"><div class="card-head"><h3>' + CR.esc(f.title) + mand + '</h3>' + CR.badge(cat) + '</div>' +
      (f.description ? '<p class="muted">' + CR.esc(f.description) + '</p>' : '') +
      '<p class="small muted">' + CR.esc(meta) + ' &middot; ' + CR.esc(f.teacher_count) + ' teacher(s)</p>' + action + '</div>';
  }

  function dashboard(forms) {
    var html = '<h1>My evaluations</h1>' +
      '<p class="actions"><a class="btn btn-sm btn-light" href="#history">History</a> <a class="btn btn-sm btn-light" href="#password">Change password</a></p>';
    if (!forms.length) html += '<div class="card"><p class="muted">No evaluation forms have been assigned to your batch yet.</p></div>';
    GROUPS.forEach(function (g) {
      var list = forms.filter(function (f) { return f.category === g[0]; });
      if (!list.length) return;
      html += '<h2 class="mt">' + g[1] + '</h2>' + list.map(formCard).join('');
    });
    view.innerHTML = html;
  }

  function history(rows) {
    var html = '<h1>History</h1><p><a href="#dashboard">&larr; Back</a></p><div class="card">';
    if (!rows.length) html += '<p class="muted">You have not submitted any evaluation yet.</p>';
    else {
      html += '<div class="table-wrap"><table><thead><tr><th>Form</th><th>Submitted</th><th></th></tr></thead><tbody>';
      rows.forEach(function (r) {
        html += '<tr><td>' + CR.esc(r.title) + '</td><td>' + CR.esc(CR.when(r.submitted_at)) + '</td>' +
          '<td><a class="btn btn-sm btn-light" href="review.html?form=' + CR.esc(r.form_id) + '">View</a></td></tr>';
      });
      html += '</tbody></table></div>';
    }
    view.innerHTML = html + '</div>';
  }

  function password() {
    view.innerHTML = '<h1>Change password</h1><p><a href="#dashboard">&larr; Back</a></p>' +
      '<div class="card narrow"><form id="pwForm">' +
      '<div class="field"><label for="cur">Current password</label><input id="cur" name="current" type="password" required autocomplete="current-password" maxlength="128"></div>' +
      '<div class="field"><label for="nxt">New password</label><input id="nxt" name="next" type="password" required minlength="8" autocomplete="new-password" maxlength="128">' +
      '<div class="hint">At least 8 characters, with a letter and a digit. You will be logged out afterwards.</div></div>' +
      '<button class="btn" type="submit">Change password</button></form></div>';
    document.getElementById('pwForm').addEventListener('submit', function (ev) {
      ev.preventDefault();
      var p = CR.formParams(ev.target);
      p.a = 'password';
      CR.post('api/student.jsp', p).then(function (r) {
        if (r.ok) location.href = r.redirect; else CR.flash('error', r.error);
      });
    });
  }

  function route() {
    CR.clearFlash();
    var h = (location.hash || '#dashboard').slice(1);
    if (h === 'password') return password();
    if (h === 'history') {
      return CR.get('api/student.jsp', { a: 'history' }).then(function (r) { if (r.ok) history(r.history); else CR.flash('error', r.error); });
    }
    return CR.get('api/student.jsp', { a: 'dashboard' }).then(function (r) { if (r.ok) dashboard(r.forms); else CR.flash('error', r.error); });
  }

  CR.start('STUDENT').then(function () {
    window.addEventListener('hashchange', route);
    route();
  }).catch(function () { });
})();

const $ = selector => document.querySelector(selector);
const icons = {
  pin: '<path d="M20 10c0 5-8 11-8 11S4 15 4 10a8 8 0 1 1 16 0Z"/><circle cx="12" cy="10" r="2.5"/>',
  plus: '<path d="M12 5v14M5 12h14"/>',
  arrow: '<path d="M5 12h14m-6-6 6 6-6 6"/>',
  calendar: '<rect x="3" y="5" width="18" height="16" rx="3"/><path d="M7 3v4m10-4v4M3 10h18"/>',
  bookmark: '<path d="M6 4h12v17l-6-4-6 4Z"/>',
  search: '<circle cx="10.5" cy="10.5" r="6.5"/><path d="m16 16 5 5"/>',
  chat: '<path d="M21 11a9 9 0 0 1-9 9H4l2-4a9 9 0 1 1 15-5Z"/>',
  check: '<path d="m5 12 5 5L20 7"/>'
};
const icon = name => '<svg class="icon" viewBox="0 0 24 24" aria-hidden="true">' + icons[name] + '</svg>';
const categories = ['Accessories', 'Electronics', 'Bags', 'Documents', 'Clothing', 'Other'];
const state = { user: null, view: 'discover', kind: 'all', category: 'all', sort: 'newest', search: '', reports: [], saved: [], threads: [] };
let afterLogin = null;
let chatTimer;
let activeChatRefresh = null;
let toastTimer;
const escapeHtml = value => String(value ?? '').replace(/[&<>"']/g, ch => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' })[ch]);
const dateText = value => {
  const date = new Date(String(value).slice(0, 10) + 'T12:00:00');
  return Number.isNaN(date.getTime()) ? '' : date.toLocaleDateString(undefined, { month: 'short', day: 'numeric', year: 'numeric' });
};
async function api(path, data) {
  const read = data === undefined;
  const attempts = read && ['/me', '/reports', '/saved', '/conversations'].includes(path) ? 4 : 1;
  for (let attempt = 0; attempt < attempts; attempt++) {
    try {
      const response = await fetch('/api' + path, read ? {} : {
        method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(data)
      });
      if ([502, 503, 504].includes(response.status)) {
        const error = new Error('The service is starting. Please try again shortly.');
        error.temporary = true;
        throw error;
      }
      const result = await response.json().catch(() => {
        const error = new Error('The service is temporarily unavailable.');
        error.temporary = true;
        throw error;
      });
      if (!response.ok) throw new Error(result.detail || 'Something went wrong. Please try again.');
      return result;
    } catch (error) {
      if (attempt + 1 >= attempts || !(error instanceof TypeError || error.temporary)) throw error;
      await new Promise(resolve => setTimeout(resolve, [2000, 5000, 10000][attempt]));
    }
  }
}
function toast(message) {
  $('#toast').textContent = message;
  $('#toast').classList.add('show');
  clearTimeout(toastTimer);
  toastTimer = setTimeout(() => $('#toast').classList.remove('show'), 3000);
}
function modal(title, body) {
  clearInterval(chatTimer);
  activeChatRefresh = null;
  $('#modalBody').innerHTML = '<div class="modal-head"><h2>' + escapeHtml(title) + '</h2><button class="close" type="button" aria-label="Close">×</button></div>' + body;
  if (!$('#modal').open) $('#modal').showModal();
}
function closeModal() { clearInterval(chatTimer); activeChatRefresh = null; $('#modal').close(); }
$('#modal').addEventListener('close', () => { clearInterval(chatTimer); activeChatRefresh = null; });
$('#modal').addEventListener('click', event => { if (event.target === $('#modal')) closeModal(); });
function requireUser(action) {
  if (state.user) { action(); return; }
  afterLogin = action;
  auth(false);
}
function auth(register) {
  modal(register ? 'Create an account' : 'Welcome back', `
    <p class="sub">${register ? 'Join your community on LostLink.' : 'Sign in to report items and connect with neighbors.'}</p>
    <form id="authForm">
      ${register ? '<label>Your name<input name="name" required maxlength="80" autocomplete="name"></label>' : ''}
      <label>Email<input name="email" type="email" required autocomplete="email"></label>
      <label>Password<input name="password" type="password" required minlength="8" maxlength="72" autocomplete="${register ? 'new-password' : 'current-password'}"></label>
      <p class="error" hidden></p>
      <button class="primary">${register ? 'Create account' : 'Sign in'}</button>
    </form>
    <div class="detail-actions"><button class="secondary" id="switchAuth">${register ? 'Sign in instead' : 'Create account'}</button>
    ${register ? '' : '<button class="secondary" id="demoLogin">Use demo account</button>'}</div>`);
  $('#switchAuth').onclick = () => auth(!register);
  const finish = async result => {
    state.user = result.user;
    updateAccount();
    closeModal();
    const action = afterLogin;
    afterLogin = null;
    await load();
    toast('Signed in');
    if (action) action();
  };
  $('#authForm').onsubmit = async event => {
    event.preventDefault();
    await formTask(event.currentTarget, async data => finish(await api(register ? '/register' : '/login', data)));
  };
  if ($('#demoLogin')) $('#demoLogin').onclick = async () => {
    try { await finish(await api('/login', { email: 'demo@lostlink.local', password: 'community123' })); }
    catch (error) { toast(error.message); }
  };
}
async function formTask(form, task) {
  const error = form.querySelector('.error');
  const button = form.querySelector('button[type="submit"], button:not([type])');
  if (error) error.hidden = true;
  if (button) button.disabled = true;
  try { await task(Object.fromEntries(new FormData(form))); }
  catch (e) { if (error) { error.textContent = e.message; error.hidden = false; } else toast(e.message); }
  finally { if (button) button.disabled = false; }
}
function updateAccount() {
  $('#account').textContent = state.user ? state.user.name : 'Sign in';
  if (typeof syncEvents === 'function') syncEvents();
}
$('#account').onclick = () => {
  if (!state.user) { afterLogin = null; auth(false); return; }
  modal('Your account', '<p>Signed in as <strong>' + escapeHtml(state.user.name) + '</strong> ' + (state.user.verifiedUser ? '<span class="verified-badge">✓ Community verified</span>' : '') + '</p><p class="sub">' + escapeHtml(state.user.email) + '</p><article class="feature-row"><h3>Community reputation</h3><p><strong>' + Number(state.user.reputationPoints || 0) + ' points</strong></p><p class="sub">Earn 5 points when a found item you reported is returned. Earn 10 points when your ownership claim is accepted.</p><p class="sub">Earn the Community verified badge after completing a return through a confirmed pickup.</p></article><div class="detail-actions"><button class="secondary" id="logout">Sign out</button></div>');
  $('#logout').onclick = async () => {
    try {
      await api('/logout', {});
      state.user = null; updateAccount(); closeModal(); await navigate('discover'); toast('Signed out');
    } catch (error) { toast(error.message); }
  };
};
function navigate(view) {
  if (!['discover', 'items', 'reports', 'messages', 'claims', 'notifications', 'dashboard', 'map'].includes(view)) view = 'discover';
  if (!['discover', 'dashboard', 'map'].includes(view) && !state.user) { requireUser(() => navigate(view)); return; }
  state.view = view; state.kind = 'all'; state.category = 'all'; state.search = ''; state.sort = 'newest';
  history.replaceState(null, '', '#' + view);
  document.querySelectorAll('[data-view]').forEach(button => button.classList.toggle('active', button.dataset.view === view));
  $('#hero').hidden = view !== 'discover';
  $('#hero').style.display = view === 'discover' ? '' : 'none';
  return load();
}
async function load() {
  if (!state.reports.length) {
    $('#content').innerHTML = '<div class="empty" role="status">Loading reports… The free server may take a minute to start.</div>';
  }
  try {
    const [reports, saved, threads, mine] = await Promise.all([
      api('/reports'), api('/saved'), state.user ? api('/conversations') : Promise.resolve([]),
      state.user ? api('/reports?scope=mine') : Promise.resolve([])
    ]);
    state.reports = [...reports, ...mine.filter(r => !reports.some(p => p.id === r.id))];
    state.saved = saved; state.threads = threads;
    render();
  } catch (error) {
    $('#content').innerHTML = '<div class="empty" role="status">Reports are temporarily unavailable. The server may still be starting. <button class="secondary" id="retry">Retry</button></div>';
    $('#retry').onclick = load;
  }
}
function render() {
  const content = $('#content');
  if (['claims', 'notifications', 'dashboard', 'map'].includes(state.view)) {
    renderFeatureView(state.view); return;
  }
  if (state.view === 'messages') {
    content.innerHTML = '<div class="section-head"><div><h2>Messages</h2><p class="sub">Conversations about community reports.</p></div></div>' +
      (state.threads.length ? state.threads.map((t, i) => '<div class="thread"><div><strong>' + escapeHtml(t.peer) + '</strong><div class="sub">' + escapeHtml(t.title) + '</div></div><button class="link-button" data-thread="' + i + '">Open ' + icon('arrow') + '</button></div>').join('') : '<div class="empty">No conversations yet. Open a report to message its reporter.</div>');
    return;
  }
  const titles = { discover: ['Community reports', 'Browse lost and found items shared by your community.'], items: ['My Items', 'Reports you have saved for later.'], reports: ['My Reports', 'Track and resolve the items you have reported.'] };
  const [title, subtitle] = titles[state.view];
  content.innerHTML = `
    <div class="section-head"><div><h2>${title}</h2><p class="sub">${subtitle}</p></div><span class="count" id="count"></span></div>
    <div class="filters">
      <div class="tabs" aria-label="Filter by status">
        ${[['all', 'All'], ['LOST', 'Lost'], ['FOUND', 'Found'], ['RESOLVED', 'Resolved']].map(([value, label]) => '<button data-kind="' + value + '" class="' + (state.kind === value ? 'selected' : '') + '">' + label + '</button>').join('')}
      </div>
      <div class="filter-controls">
        <label class="search-box">${icon('search')}<input id="search" placeholder="Search items" aria-label="Search items" value="${escapeHtml(state.search)}"></label>
        <select id="category" aria-label="Category"><option value="all">All categories</option>${categories.map(c => '<option ' + (state.category === c ? 'selected' : '') + '>' + c + '</option>').join('')}</select>
        <select id="sort" aria-label="Sort reports">${[['newest', 'Newest first'], ['oldest', 'Oldest first'], ['date', 'Item date']].map(([v, l]) => '<option value="' + v + '" ' + (state.sort === v ? 'selected' : '') + '>' + l + '</option>').join('')}</select>
      </div>
    </div><div class="feature-actions">
      ${state.view === 'discover' ? '<button class="secondary" data-view="map">Map & nearby</button>' : ''}
    </div><div id="grid" class="grid"></div>`;
  $('#search').oninput = event => { state.search = event.target.value; renderCards(); };
  $('#category').onchange = event => { state.category = event.target.value; renderCards(); };
  $('#sort').onchange = event => { state.sort = event.target.value; renderCards(); };
  renderCards();
}
function renderCards() {
  let rows = state.reports.filter(r => {
    if (r.archived && state.view !== 'reports') return false;
    if (state.view === 'items' && !state.saved.includes(r.id)) return false;
    if (state.view === 'reports' && r.ownerId !== state.user.id) return false;
    const status = r.resolved ? 'RESOLVED' : r.kind;
    if (state.kind !== 'all' && state.kind !== status) return false;
    if (state.category !== 'all' && r.category !== state.category) return false;
    return [r.title, r.location, r.category, r.description].join(' ').toLowerCase().includes(state.search.trim().toLowerCase());
  });
  rows.sort((a, b) => state.sort === 'oldest' ? a.id - b.id : state.sort === 'date' ? String(b.date).localeCompare(String(a.date)) : String(b.createdAt).localeCompare(String(a.createdAt)) || b.id - a.id);
  $('#count').textContent = rows.length + (rows.length === 1 ? ' report' : ' reports');
  $('#grid').className = rows.length ? 'grid' : '';
  $('#grid').innerHTML = rows.length ? rows.map(card).join('') : '<div class="empty">No reports here yet. Try another filter or report an item.</div>';
}
function imageMarkup(r, className = '') {
  if (r.image && (r.image.startsWith('/art/') || /^data:image\/(png|jpeg|webp);base64,/.test(r.image)))
    return '<img class="' + className + '" src="' + escapeHtml(r.image) + '" alt="' + escapeHtml(r.title) + '">';
  return '<div class="placeholder">' + icon('pin') + '</div>';
}
function card(r) {
  const status = r.archived ? 'Archived' : r.resolved ? 'Resolved' : r.kind === 'LOST' ? 'Lost' : 'Found';
  const saved = state.saved.includes(r.id);
  return `<article class="card">
    <div class="card-media">${imageMarkup(r)}<span class="badge ${status.toLowerCase()}">${status}</span>
      <button class="save ${saved ? 'saved' : ''}" data-save="${r.id}" aria-label="${saved ? 'Remove saved item' : 'Save item'}">${icon('bookmark')}</button></div>
    <div class="card-body"><div class="category">${escapeHtml(r.category)}</div><h3>${escapeHtml(r.title)}</h3>
      <div class="meta">${icon('pin')}${escapeHtml(r.location)}</div>
      <div class="meta">${icon('calendar')}${dateText(r.date)}</div>
      <div class="card-footer"><span class="sub">${escapeHtml(r.reporter)} ${r.verifiedUser ? '<span class="verified-badge" title="Completed a confirmed item return">✓ Community verified</span>' : ''}</span><button class="link-button" data-detail="${r.id}">View report ${icon('arrow')}</button></div>
    </div></article>`;
}
async function toggleSave(id) {
  requireUser(async () => {
    try { const result = await api('/reports/' + id + '/save', {}); await load(); toast(result.saved ? 'Saved to My Items' : 'Removed from My Items'); }
    catch (error) { toast(error.message); }
  });
}
function detail(id) {
  const r = state.reports.find(item => item.id === id);
  if (!r) return;
  modal(r.title, `${imageMarkup(r, 'detail-image')}
    <p class="category">${escapeHtml(r.category)} · ${r.resolved ? 'Resolved' : r.kind}</p>
    <div class="meta">${icon('pin')}${escapeHtml(r.location)}</div>
    <div class="meta">${icon('calendar')}${dateText(r.date)}</div>
    <p>${escapeHtml(r.description)}</p><p class="sub">Reported by ${escapeHtml(r.reporter)} ${r.verifiedUser ? '<span class="verified-badge">✓ Community verified</span>' : ''}</p>
    <div class="detail-actions">
    ${state.user?.id === r.ownerId ? (r.resolved ? '' : '<button class="primary" id="resolve">Mark resolved</button>') : '<button class="primary" id="contact">' + icon('chat') + ' Message reporter</button>'}
    <button class="secondary" id="detailSave">${state.saved.includes(id) ? 'Remove saved item' : 'Save item'}</button>
    <button class="secondary" id="findMatches">Find matches</button>
    ${state.user?.id === r.ownerId ? '<button class="secondary" id="qrLabel">Print QR label</button>' : ''}
    ${state.user?.id !== r.ownerId ? '<button class="secondary" id="claimItem">Submit claim</button><button class="secondary" id="pickupItem">Arrange pickup</button>' : ''}
    <button class="secondary" id="flagItem">Flag report</button></div>`);
  $('#findMatches').onclick = () => showMatches(r);
  if ($('#qrLabel')) $('#qrLabel').onclick = () => showQrLabel(r);
  if ($('#claimItem')) $('#claimItem').onclick = () => requireUser(() => claimForm(r));
  if ($('#pickupItem')) $('#pickupItem').onclick = () => requireUser(() => pickupForm(r));
  $('#flagItem').onclick = () => requireUser(() => flagForm(r));
  $('#detailSave').onclick = () => { closeModal(); toggleSave(id); };
  if ($('#contact')) $('#contact').onclick = () => { closeModal(); requireUser(() => chat(id, r.ownerId, r.reporter)); };
  if ($('#resolve')) $('#resolve').onclick = async () => {
    try { await api('/reports/' + id + '/resolve', {}); closeModal(); await load(); toast('Report marked resolved'); }
    catch (error) { toast(error.message); }
  };
}
function pickupForm(report) {
  closeModal();
  const min = new Date(Date.now() + 10 * 60000);
  const max = new Date(Date.now() + 30 * 86400000);
  const local = value => new Date(value.getTime() - value.getTimezoneOffset() * 60000).toISOString().slice(0, 16);
  modal('Arrange pickup', '<p class="sub">Suggest a time and place to return this item. The reporter can accept or decline.</p>' +
    '<form id="pickupForm"><label>Pickup time<input name="pickupAt" type="datetime-local" min="' + local(min) + '" max="' + local(max) + '" required></label>' +
    '<label>Pickup location<input name="location" maxlength="180" value="' + escapeHtml(report.location) + '" required></label>' +
    '<label>Note (optional)<textarea name="note" maxlength="500"></textarea></label>' +
    '<p class="error" hidden></p><button class="primary">Send pickup request</button></form>');
  $('#pickupForm').onsubmit = async event => {
    event.preventDefault();
    const form = event.currentTarget;
    try {
      await api('/reports/' + report.id + '/pickups', Object.fromEntries(new FormData(form)));
      closeModal(); toast('Pickup request sent');
    } catch (error) { const el = form.querySelector('.error'); el.textContent = error.message; el.hidden = false; }
  };
}
async function showQrLabel(report) {
  const url = new URL(location.pathname, location.origin);
  url.search = '';
  url.hash = '';
  url.searchParams.set('report', report.id);
  try {
    const response = await fetch('/api/reports/' + report.id + '/qr', {
      method: 'POST', headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ url: url.href })
    });
    if (!response.ok) throw new Error('Could not generate QR label');
    const imageUrl = URL.createObjectURL(await response.blob());
    modal('QR label', '<p class="sub">Scanning this label opens the public report.</p>' +
      '<div class="qr-preview"><img alt="Report QR code" src="' + imageUrl + '"><strong>' +
      escapeHtml(report.title) + '</strong></div><div class="detail-actions">' +
      '<button class="primary" id="printQr">Print label</button>' +
      '<a class="secondary" download="lostlink-report-' + report.id + '.png" href="' + imageUrl + '">Download PNG</a></div>');
    $('#printQr').onclick = () => {
      const label = document.createElement('div');
      label.id = 'qrPrint';
      label.innerHTML = '<img alt="QR code" src="' + imageUrl + '"><strong>' + escapeHtml(report.title) + '</strong><span>LostLink</span>';
      document.body.append(label);
      window.addEventListener('afterprint', () => label.remove(), { once: true });
      window.print();
    };
    $('#modal').addEventListener('close', () => URL.revokeObjectURL(imageUrl), { once: true });
  } catch (error) { toast(error.message); }
}
function chat(reportId, peerId, peerName) {
  modal('Chat with ' + peerName, `<div class="chat-log" id="chatLog"></div>
    <form id="chatForm"><label>Message<textarea name="message" required maxlength="2000" placeholder="Write a message"></textarea></label>
    <p class="error" hidden></p><button class="primary">Send message</button></form>`);
  const refresh = async () => {
    try {
      const messages = await api('/reports/' + reportId + '/messages/' + peerId);
      if (!$('#chatLog')) return;
      const log = $('#chatLog');
      const atBottom = log.scrollHeight - log.scrollTop - log.clientHeight < 35;
      log.innerHTML = messages.length ? messages.map(m => '<div class="bubble ' + (m.senderId === state.user.id ? 'mine' : '') + '">' + escapeHtml(m.body) + '</div>').join('') : '<p class="sub">Start the conversation below.</p>';
      if (atBottom) log.scrollTop = log.scrollHeight;
    } catch (error) { toast(error.message); clearInterval(chatTimer); }
  };
  refresh();
  activeChatRefresh = report => { if (Number(report) === reportId) refresh(); };
  chatTimer = setInterval(refresh, 15000);
  $('#chatForm').onsubmit = async event => {
    event.preventDefault();
    const form = event.currentTarget;
    await formTask(form, async data => {
      await api('/reports/' + reportId + '/messages/' + peerId, data);
      form.reset(); await refresh();
    });
  };
}
function reportForm() {
  const today = new Date();
  const localDate = [today.getFullYear(), String(today.getMonth() + 1).padStart(2, '0'), String(today.getDate()).padStart(2, '0')].join('-');
  modal('Report an item', `<form id="reportForm">
    <div class="form-row"><label>Report type<select name="kind" class="form-select"><option value="LOST">Lost</option><option value="FOUND">Found</option></select></label>
    <label>Category<select name="category" class="form-select">${categories.map(c => '<option>' + c + '</option>').join('')}</select></label></div>
    <label>Item name<input name="title" required maxlength="120" placeholder="e.g. Blue backpack"></label>
    <label>Location<input name="location" required maxlength="150" placeholder="Where was it lost or found?"></label>
    <details><summary>Pin an approximate location on the map</summary><div id="pickMap" class="map-panel"></div>
      <p class="sub" id="pinText">Click the map to place a pin. This location will be public.</p>
      <div class="form-row"><label>Latitude<input name="latitude" type="number" min="-90" max="90" step="any"></label>
      <label>Longitude<input name="longitude" type="number" min="-180" max="180" step="any"></label></div></details>
    <label>Date<input name="date" type="date" required max="${localDate}" value="${localDate}"></label>
    <label>Description<textarea name="description" required maxlength="2000" placeholder="Describe the item and any helpful details"></textarea></label>
    <label>Photo (optional, up to 5 MB)<input id="photo" type="file" accept="image/png,image/jpeg,image/webp"></label>
    <div id="photoPreview"></div>
    <p class="error" hidden></p><button class="primary">Publish report</button></form>`);
  setupReportMap();
  $('#photo').onchange = () => {
    const file = $('#photo').files[0];
    const preview = $('#photoPreview');
    preview.replaceChildren();
    if (file && file.size <= 5 * 1024 * 1024) {
      const image = document.createElement('img');
      image.className = 'detail-image'; image.alt = 'Selected photo preview';
      const url = URL.createObjectURL(file);
      image.onload = image.onerror = () => URL.revokeObjectURL(url);
      image.src = url; preview.append(image);
    }
  };
  $('#reportForm').onsubmit = async event => {
    event.preventDefault();
    await formTask(event.currentTarget, async data => {
      const file = $('#photo').files[0];
      if (file && (!['image/png', 'image/jpeg', 'image/webp'].includes(file.type) || file.size > 5 * 1024 * 1024)) throw new Error('Choose a PNG, JPEG or WebP under 5 MB.');
      data.image = file ? await new Promise((resolve, reject) => {
        const reader = new FileReader(); reader.onload = () => resolve(reader.result); reader.onerror = reject; reader.readAsDataURL(file);
      }) : '';
      await api('/reports', data); closeModal(); await navigate('reports'); toast('Report published');
    });
  };
}
$('#brandIcon').innerHTML = icon('pin');
$('#plusIcon').innerHTML = icon('plus');
$('#arrowIcon').innerHTML = icon('arrow');
$('#reportButton').onclick = $('#heroReport').onclick = () => requireUser(reportForm);
$('#browse').onclick = () => $('#content').scrollIntoView({ behavior: 'smooth' });
$('#footerYear').textContent = new Date().getFullYear();
$('#footerReport').onclick = () => requireUser(reportForm);
document.querySelectorAll('[data-footer-view]').forEach(button => {
  button.onclick = async () => {
    await navigate(button.dataset.footerView);
    if (state.view === button.dataset.footerView) window.scrollTo({ top: 0, behavior: 'smooth' });
  };
});
window.addEventListener('hashchange', () => navigate(location.hash.slice(1) || 'discover'));
document.addEventListener('click', event => {
  const button = event.target.closest('button');
  if (!button) return;
  if (button.classList.contains('close')) closeModal();
  if (button.dataset.view) navigate(button.dataset.view);
  if (button.dataset.kind) { state.kind = button.dataset.kind; render(); }
  if (button.dataset.save) toggleSave(Number(button.dataset.save));
  if (button.dataset.detail) detail(Number(button.dataset.detail));
  if (button.dataset.thread !== undefined) {
    const t = state.threads[Number(button.dataset.thread)];
    chat(t.reportId, t.peerId, t.peer);
  }
});
(async () => {
  try { const result = await api('/me'); state.user = result.user || null; updateAccount(); }
  catch (error) { toast(error.message); }
  await navigate(location.hash.slice(1) || 'discover');
  const reportId = Number(new URLSearchParams(location.search).get('report'));
  if (reportId > 0) {
    if (state.reports.some(r => r.id === reportId)) detail(reportId);
    else toast('This report is unavailable.');
  }
})();


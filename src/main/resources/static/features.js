let eventStream;
let eventMember;
let browseMap;
const pickupLocationTimers = new Map();
let imageExtractor;
let notificationKind = '';
let notificationUnread = false;
let notificationCursors = [null];
const notificationLabels = { MATCH: 'Matches', MESSAGE: 'Messages', CLAIM: 'Claims', RESOLUTION: 'Resolutions', NEARBY: 'Nearby', GENERAL: 'General' };

async function renderNearbySettings() {
  const panel = document.createElement('article');
  panel.className = 'feature-row';
  panel.innerHTML = '<h3>Nearby alerts</h3><p class="sub">Get alerts for new reports with map coordinates near your chosen area.</p>';
  $('#notificationSettings').after(panel);
  try {
    const result = await api('/nearby-alerts');
    const s = result.settings || {};
    panel.innerHTML += `<form id="nearbyForm">
      <label>Latitude<input name="latitude" type="number" min="-90" max="90" step="any" required></label>
      <label>Longitude<input name="longitude" type="number" min="-180" max="180" step="any" required></label>
      <button type="button" class="secondary" id="nearbyLocate">Use my location</button>
      <label>Radius (km)<input name="radius" type="number" min="1" max="50" step="any" required></label>
      <label>Category<select name="category">${['All','Accessories','Electronics','Bags','Documents','Clothing','Other'].map(x => '<option>' + x + '</option>').join('')}</select></label>
      <label>Report type<select name="kind"><option value="ALL">All</option><option value="LOST">Lost</option><option value="FOUND">Found</option></select></label>
      <button type="submit">Save nearby alerts</button>
      <button type="button" class="secondary" id="nearbyOff">Turn off</button>
      <p class="sub" id="nearbyStatus"></p></form>`;
    const form = panel.querySelector('form');
    form.elements.latitude.value = s.latitude ?? '';
    form.elements.longitude.value = s.longitude ?? '';
    form.elements.radius.value = s.radius ?? 5;
    form.elements.category.value = s.category || 'All';
    form.elements.kind.value = s.kind || 'ALL';
    const status = panel.querySelector('#nearbyStatus');
    const update = enabled => { status.textContent = enabled ? 'Nearby alerts enabled.' : 'Nearby alerts off.'; };
    update(result.enabled);
    panel.querySelector('#nearbyLocate').onclick = () => {
      if (!navigator.geolocation) { toast('Location is unavailable'); return; }
      navigator.geolocation.getCurrentPosition(p => {
        form.elements.latitude.value = p.coords.latitude.toFixed(4);
        form.elements.longitude.value = p.coords.longitude.toFixed(4);
        toast('Location filled in. Save to enable alerts.');
      }, () => toast('Could not get location. Enter coordinates manually.'));
    };
    form.onsubmit = async event => {
      event.preventDefault();
      try {
        await api('/nearby-alerts', Object.fromEntries(new FormData(form)));
        update(true);
        toast('Nearby alerts saved');
      } catch (error) { toast(error.message); }
    };
    panel.querySelector('#nearbyOff').onclick = async () => {
      try { await api('/nearby-alerts', { enabled: false }); update(false); toast('Nearby alerts turned off'); }
      catch (error) { toast(error.message); }
    };
  } catch (error) { panel.append(document.createTextNode('Could not load nearby settings.')); }
}

function applyTheme(dark) {
  document.documentElement.dataset.theme = dark ? 'dark' : 'light';
  $('#themeToggle').setAttribute('aria-pressed', String(dark));
  $('#themeToggle').title = dark ? 'Use light theme' : 'Use dark theme';
}
let darkTheme = false;
try { darkTheme = localStorage.getItem('lostlink-theme') === 'dark'; } catch (_) {}
applyTheme(darkTheme);
$('#themeToggle').onclick = () => {
  darkTheme = !darkTheme;
  applyTheme(darkTheme);
  try { localStorage.setItem('lostlink-theme', darkTheme ? 'dark' : 'light'); } catch (_) {}
};

function addTiles(map) {
  L.tileLayer('https://{s}.tile.openstreetmap.org/{z}/{x}/{y}.png', {
    maxZoom: 19, attribution: '&copy; <a href="https://www.openstreetmap.org/copyright">OpenStreetMap</a> contributors'
  }).addTo(map);
}
function setupReportMap() {
  const panel = $('#pickMap');
  const details = panel.closest('details');
  let map, marker;
  details.addEventListener('toggle', () => {
    if (!details.open || typeof L === 'undefined') return;
    if (!map) {
      map = L.map(panel).setView([20, 0], 2);
      addTiles(map);
      map.on('click', event => {
        const { lat, lng } = event.latlng;
        const form = $('#reportForm');
        form.elements.latitude.value = lat.toFixed(5);
        form.elements.longitude.value = lng.toFixed(5);
        if (marker) marker.setLatLng(event.latlng);
        else marker = L.marker(event.latlng).addTo(map);
        $('#pinText').textContent = 'Approximate public pin selected.';
      });
    }
    setTimeout(() => map.invalidateSize(), 0);
  });
}
function renderMapView() {
  if (browseMap) { browseMap.remove(); browseMap = null; }
  $('#content').innerHTML = '<div class="section-head"><div><h2>Map & nearby</h2><p class="sub">Select a point on the map to find nearby reports.</p></div>' +
    '<button class="secondary" data-view="discover">Browse list</button></div>' +
    '<div class="feature-actions"><label>Radius <select id="radius"><option value="5">5 km</option><option value="25" selected>25 km</option><option value="100">100 km</option><option value="0">Any distance</option></select></label>' +
    '<label>Type <select id="mapKind"><option value="all">Lost and found</option><option value="LOST">Lost</option><option value="FOUND">Found</option></select></label>' +
    '<label>Category <select id="mapCategory"><option value="all">All categories</option>' +
    ['Accessories','Electronics','Bags','Documents','Clothing','Other'].map(x => '<option>' + x + '</option>').join('') + '</select></label>' +
    '<button class="secondary" id="locate">Use my location</button><span class="sub" id="mapHint">Map tiles are provided by OpenStreetMap.</span></div>' +
    '<div id="browseMap" class="map-panel large-map" aria-label="Map of reports"></div><h3 id="mapResultCount"></h3><div id="mapResults" class="map-results"></div>';
  if (typeof L === 'undefined') { $('#mapResults').textContent = 'Map unavailable.'; return; }
  browseMap = L.map('browseMap').setView([20, 0], 2);
  addTiles(browseMap);
  const pins = state.reports.filter(r => !r.archived && LostLinkMatching.hasPin(r));
  const layer = L.layerGroup().addTo(browseMap);
  let center = null, centerMarker;
  function draw() {
    const radius = Number($('#radius').value);
    const kind = $('#mapKind').value;
    const category = $('#mapCategory').value;
    const rows = pins.filter(r => (kind === 'all' || r.kind === kind) &&
      (category === 'all' || r.category === category))
      .map(r => ({ report: r, km: center ? LostLinkMatching.distanceKm(center, r) : null }))
      .filter(row => !center || !radius || row.km <= radius).sort((a, b) => (a.km ?? 0) - (b.km ?? 0));
    layer.clearLayers();
    rows.forEach(({ report: r }) => {
      const popup = document.createElement('div');
      const label = document.createElement('strong'); label.textContent = (r.resolved ? 'Resolved · ' : r.kind === 'LOST' ? 'Lost · ' : 'Found · ') + r.title;
      const button = document.createElement('button'); button.textContent = 'View report'; button.dataset.detail = r.id;
      popup.append(label, document.createElement('br'), button);
      L.marker([r.latitude, r.longitude]).bindPopup(popup).addTo(layer);
    });
    $('#mapResultCount').textContent = rows.length + (rows.length === 1 ? ' report on the map' : ' reports on the map');
    $('#mapResults').innerHTML = rows.length ? rows.map(({ report: r, km }) =>
      '<button class="secondary" data-detail="' + r.id + '">' + escapeHtml(r.kind === 'LOST' ? 'Lost: ' : 'Found: ') +
      escapeHtml(r.title) + ' · ' + escapeHtml(r.category) +
      (km === null ? '' : ' · ' + km.toFixed(1) + ' km') + (r.resolved ? ' · Resolved' : '') + '</button>').join('') :
      '<div class="empty">No reports match this area and filter. Reports need an approximate map pin to appear.</div>';
  }
  function setCenter(lat, lng) {
    center = { latitude: lat, longitude: lng };
    if (centerMarker) centerMarker.setLatLng([lat, lng]);
    else centerMarker = L.circleMarker([lat, lng], { radius: 8, color: '#ec795c' }).addTo(browseMap);
    $('#mapHint').textContent = 'Showing reports near the selected point.';
    draw();
  }
  browseMap.on('click', e => setCenter(e.latlng.lat, e.latlng.lng));
  $('#radius').onchange = draw;
  $('#mapKind').onchange = draw;
  $('#mapCategory').onchange = draw;
  $('#locate').onclick = () => {
    if (!navigator.geolocation) { toast('Location is unavailable in this browser'); return; }
    navigator.geolocation.getCurrentPosition(position => {
      if (state.view !== 'map') return;
      const { latitude, longitude } = position.coords;
      browseMap.setView([latitude, longitude], 11);
      setCenter(latitude, longitude);
    }, () => toast('Location unavailable. Select a point on the map instead.'), { timeout: 10000 });
  };
  if (pins.length) browseMap.fitBounds(pins.map(r => [r.latitude, r.longitude]), { maxZoom: 12, padding: [25, 25] });
  draw();
}

function showMatches(report) {
  const rows = state.reports.filter(r => r.ownerId !== report.ownerId && !r.archived && !r.resolved)
    .map(r => ({ report: r, score: LostLinkMatching.score(report, r) }))
    .filter(row => row.score >= 40).sort((a, b) => b.score - a.score).slice(0, 12);
  modal('Possible matches', '<p class="sub">Suggestions use item type, category, dates, descriptions and location. Scores are estimates.</p>' +
    '<div class="feature-list">' + (rows.length ? rows.map(({ report: r, score }) =>
      '<button class="secondary" data-detail="' + r.id + '">' + escapeHtml(r.title) + ' · ' + score + '/100</button>').join('') :
      '<p class="sub">No close matches yet.</p>') + '</div>' +
    (report.image ? '<div class="detail-actions"><button class="primary" id="aiMatch">Compare photos with AI</button></div>' +
      '<p class="sub">Downloads a model from Hugging Face and runs it in your browser. Up to eight photos are compared.</p><div id="aiResults" role="status"></div>' : ''));
  if ($('#aiMatch')) $('#aiMatch').onclick = async () => {
    const button = $('#aiMatch'), results = $('#aiResults');
    const candidates = state.reports.filter(r => r.id !== report.id && r.image && r.kind !== report.kind && !r.archived && !r.resolved)
      .sort((a, b) => LostLinkMatching.score(report, b) - LostLinkMatching.score(report, a)).slice(0, 8);
    if (!candidates.length) { results.textContent = 'No opposite-type reports with photos are available.'; return; }
    button.disabled = true; results.textContent = 'Loading image model and comparing photos…';
    try {
      if (!imageExtractor) {
        const { pipeline, env } = await import('/vendor/transformers/transformers.min.js');
        env.backends.onnx.wasm.wasmPaths = new URL('/vendor/transformers/', location.href).href;
        env.backends.onnx.wasm.numThreads = 1;
        imageExtractor = await pipeline('image-feature-extraction', 'Xenova/clip-vit-base-patch32', { dtype: 'q8' });
      }
      const base = await imageExtractor(await imageForModel(report.image));
      const scores = [];
      for (const candidate of candidates) {
        const vector = await imageExtractor(await imageForModel(candidate.image));
        scores.push({ report: candidate, score: LostLinkMatching.cosine(base.data, vector.data) });
      }
      scores.sort((a, b) => b.score - a.score);
      if (!results.isConnected) return;
      results.innerHTML = '<p class="sub">Photo similarity is a suggestion, not proof of ownership.</p><div class="feature-list">' +
        scores.map(({ report: r, score }) => '<button class="secondary" data-detail="' + r.id + '">' +
          escapeHtml(r.title) + ' · ' + (score * 100).toFixed(1) + '%</button>').join('') + '</div>';
    } catch (error) {
      console.warn('Photo matching could not finish:', error.message);
      if (results.isConnected) results.textContent = 'The model could not load. Check your connection or use the text matches above.';
      imageExtractor = null;
    } finally { button.disabled = false; }
  };
}

function imageForModel(source) {
  return new Promise((resolve, reject) => {
    const image = new Image();
    image.onload = () => {
      const canvas = document.createElement('canvas');
      canvas.width = canvas.height = 256;
      const context = canvas.getContext('2d');
      const scale = Math.min(256 / image.width, 256 / image.height);
      const width = image.width * scale, height = image.height * scale;
      context.fillStyle = '#ffffff'; context.fillRect(0, 0, 256, 256);
      context.drawImage(image, (256 - width) / 2, (256 - height) / 2, width, height);
      resolve(canvas.toDataURL('image/png'));
    };
    image.onerror = () => reject(new Error('Image could not be decoded'));
    image.src = source;
  });
}

function claimForm(report) {
  modal('Claim ' + report.title, '<p class="sub">Describe details that help the reporter recognize the owner.</p>' +
    '<form id="claimForm"><label>Proof of ownership<textarea name="proof" required maxlength="2000"></textarea></label>' +
    '<p class="error" hidden></p><button class="primary">Submit claim</button></form>');
  $('#claimForm').onsubmit = event => {
    event.preventDefault();
    formTask(event.currentTarget, async data => {
      await api('/reports/' + report.id + '/claims', data); closeModal(); toast('Claim submitted');
    });
  };
}
function flagForm(report) {
  modal('Flag ' + report.title, '<p class="sub">Explain why this report needs a review.</p>' +
    '<form id="flagForm"><label>Reason<textarea name="reason" required maxlength="500"></textarea></label>' +
    '<p class="error" hidden></p><button class="primary">Submit flag</button></form>');
  $('#flagForm').onsubmit = event => {
    event.preventDefault();
    formTask(event.currentTarget, async data => {
      await api('/reports/' + report.id + '/flag', data); closeModal(); toast('Report flagged for review');
    });
  };
}

function syncEvents() {
  if (eventMember === state.user?.id) return;
  if (eventStream) eventStream.close();
  eventStream = null; eventMember = state.user?.id;
  $('#alertCount').hidden = true;
  if (!eventMember) return;
  updateAlertCount();
  if (typeof EventSource === 'undefined') return;
  eventStream = new EventSource('/api/events');
  eventStream.addEventListener('chat', event => { if (activeChatRefresh) activeChatRefresh(event.data); });
  eventStream.addEventListener('notification', () => {
    updateAlertCount(); toast('New LostLink notification');
    if (state.view === 'notifications') renderFeatureView('notifications');
  });
}
async function updateAlertCount() {
  if (!state.user) return;
  try {
    const summary = await api('/notifications/summary');
    const count = summary.unread;
    $('#alertCount').textContent = count;
    $('#alertCount').hidden = !count;
  } catch (_) {}
}
setInterval(updateAlertCount, 60000);

function notificationPath() {
  const params = new URLSearchParams({ limit: '30', unread: String(notificationUnread) });
  if (notificationKind) params.set('kind', notificationKind);
  const cursor = notificationCursors[notificationCursors.length - 1];
  if (cursor !== null) params.set('before', cursor);
  return '/notifications?' + params.toString();
}
function emailStateLabel(value) {
  return ({ SKIPPED: 'In-app only', PENDING: 'Email queued', SENDING: 'Email sending',
    RETRY: 'Email retry scheduled', SENT: 'Email sent', FAILED: 'Email failed' })[value] || 'In-app only';
}
async function renderFeatureView(view) {
  if (view === 'map') { renderMapView(); return; }
  const content = $('#content');
  content.innerHTML = '<div class="empty" role="status">Loading…</div>';
  try {
    if (view === 'claims') {
      const rows = await api('/claims');
      if (state.view !== view) return;
      content.innerHTML = '<div class="section-head"><div><h2>Claims</h2><p class="sub">Track your claims and review claims on your reports.</p></div></div>' +
        (rows.length ? rows.map(r => '<article class="feature-row"><h3>' + escapeHtml(r.title) + ' · ' + escapeHtml(r.status) + '</h3>' +
          '<p>' + escapeHtml(r.claimant) + ': ' + escapeHtml(r.proof) + '</p>' +
          (r.ownerId === state.user.id && r.status === 'PENDING' ? '<div class="feature-actions">' +
          '<button class="primary" data-decision="ACCEPTED" data-claim="' + r.id + '">Accept</button>' +
          '<button class="secondary" data-decision="DECLINED" data-claim="' + r.id + '">Decline</button></div>' : '') + '</article>').join('') :
          '<div class="empty">No claims yet.</div>');
    } else if (view === 'notifications') {
      const rows = await api(notificationPath());
      if (state.view !== view) return;
      content.innerHTML = '<div class="section-head"><h2>Notifications</h2><button class="secondary" id="markRead">Mark all read</button></div>' +
        '<div class="feature-actions"><label>Type <select id="notificationKind"><option value="">All types</option>' +
        Object.entries(notificationLabels).map(([key, label]) => '<option value="' + key + '" ' +
          (notificationKind === key ? 'selected' : '') + '>' + label + '</option>').join('') + '</select></label>' +
        '<label class="check-label"><input type="checkbox" id="unreadOnly" ' + (notificationUnread ? 'checked' : '') + '> Unread only</label></div>' +
        (rows.length ? rows.map(r => '<article class="feature-row"><strong>' + (r.read ? '' : '● ') +
          escapeHtml(r.message) + '</strong><p class="sub">' + escapeHtml(notificationLabels[r.kind] || 'General') + ' · ' +
          escapeHtml(r.createdAt) + ' · ' + escapeHtml(emailStateLabel(r.emailState)) + '</p><div class="feature-actions">' +
          '<button class="link-button" data-detail="' + r.reportId + '" data-notification-open="' + r.id + '">View report</button>' +
          (r.read ? '' : '<button class="secondary" data-notification-read="' + r.id + '">Mark read</button>') +
          (r.emailState === 'FAILED' ? '<button class="secondary" data-email-retry="' + r.id + '">Retry email</button>' : '') +
          '</div></article>').join('') : '<div class="empty">No notifications here.</div>') +
        '<div class="feature-actions"><button class="secondary" id="previousAlerts" ' +
        (notificationCursors.length === 1 ? 'disabled' : '') + '>Previous</button>' +
        '<button class="secondary" id="nextAlerts" ' + (rows.length < 30 ? 'disabled' : '') + '>Next</button></div>';
      $('#notificationKind').onchange = event => {
        notificationKind = event.target.value; notificationCursors = [null]; renderFeatureView(view);
      };
      $('#unreadOnly').onchange = event => {
        notificationUnread = event.target.checked; notificationCursors = [null]; renderFeatureView(view);
      };
      $('#previousAlerts').onclick = () => { notificationCursors.pop(); renderFeatureView(view); };
      $('#nextAlerts').onclick = () => { notificationCursors.push(rows[rows.length - 1].id); renderFeatureView(view); };
      $('#markRead').onclick = async () => {
        try { await api('/notifications/read', {}); updateAlertCount(); renderFeatureView(view); }
        catch (error) { toast(error.message); }
      };
    } else {
      const stats = await api('/stats');
      const preferences = state.user ? await api('/preferences') : null;
      const pickups = state.user ? await api('/pickups') : [];
      if (state.view !== view) return;
      content.innerHTML = '<div class="section-head"><div><h2>Community dashboard</h2><p class="sub">Activity across LostLink.</p></div></div>' +
        '<div class="stats-grid">' + [['Total reports', stats.total], ['Active lost', stats.lost],
          ['Active found', stats.found], ['Resolved', stats.resolved]].map(([label, value]) =>
          '<div class="stat"><strong>' + Number(value) + '</strong><span>' + label + '</span></div>').join('') + '</div>' +
        (state.user ? '<article class="feature-row"><h3>Pickup schedule</h3><p class="sub">Coordinate a time to return an item. Open a report and choose Arrange pickup to suggest a time.</p>' +
          (pickups.length ? pickups.map(p => '<div class="thread"><div><strong>' + escapeHtml(p.title) + '</strong><div>' +
            escapeHtml(new Date(p.pickupAt).toLocaleString()) + ' · ' + escapeHtml(p.location) + '</div><div class="sub">' +
            escapeHtml(p.status) + ' · ' + escapeHtml(p.requesterId === state.user.id ? 'Requested by you' : 'Requested by ' + p.requester) +
            (p.note ? ' · ' + escapeHtml(p.note) : '') + '</div></div><div class="detail-actions">' +
            (p.status === 'PENDING' && p.recipientId === state.user.id ? '<button class="secondary" data-pickup="' + p.id + '" data-pickup-status="ACCEPTED">Accept</button><button class="secondary" data-pickup="' + p.id + '" data-pickup-status="DECLINED">Decline</button>' : '') +
            (p.status === 'ACCEPTED' ? '<button class="secondary" data-pickup="' + p.id + '" data-pickup-status="COMPLETED">Complete</button>' : '') +
            (p.status === 'PENDING' && p.requesterId === state.user.id ? '<button class="secondary" data-pickup="' + p.id + '" data-pickup-status="CANCELLED">Cancel</button>' : '') +
            (p.status === 'ACCEPTED' ? '<button class="secondary" data-share-location="' + p.id + '">Share my location</button><button class="secondary" data-stop-location="' + p.id + '">Stop sharing</button><button class="secondary" data-view-location="' + p.id + '">View shared location</button><span class="sub" id="pickup-location-' + p.id + '">Location sharing is off.</span>' : '') +
            '</div></div>').join('') : '<p class="sub">No pickup requests yet.</p>') + '</article>' : '') +
        (state.user ? '<article class="feature-row reputation-card"><div><h3>Your community reputation</h3>' +
          '<p class="sub">Points recognise members who help return belongings.</p></div>' +
          '<div class="reputation-score"><strong>' + Number(state.user.reputationPoints || 0) +
          '</strong><span>points</span></div><p class="sub">Earn 5 points when you resolve a found item you reported. Earn 10 points when an ownership claim you submitted is accepted.</p></article>' : '') +
        (preferences ? '<article class="feature-row" id="notificationSettings"><h3>Notification preferences</h3><label class="check-label">' +
          '<input type="checkbox" id="emailPreference" ' + (preferences.emailNotifications ? 'checked' : '') +
          '> Enable email notifications</label><p class="sub">' +
          (preferences.mailConfigured ? 'Email delivery is configured.' : 'Email delivery is not configured on this server.') +
          '</p><div class="notification-types">' + Object.entries(notificationLabels).map(([key, label]) =>
            '<label class="check-label"><input type="checkbox" data-email-type="' + key + '" ' +
            (preferences.types[key] ? 'checked' : '') + '> ' + label + '</label>').join('') + '</div></article>' : '');
      if ($('#notificationSettings')) {
        renderNearbySettings();
        const settings = $('#notificationSettings');
        let saved = preferences;
        settings.onchange = async () => {
          const types = {};
          settings.querySelectorAll('[data-email-type]').forEach(input => { types[input.dataset.emailType] = input.checked; });
          const controls = settings.querySelectorAll('input');
          controls.forEach(input => { input.disabled = true; });
          try {
            saved = await api('/preferences', { emailNotifications: $('#emailPreference').checked, types });
            toast('Notification preferences saved');
          } catch (error) {
            $('#emailPreference').checked = saved.emailNotifications;
            settings.querySelectorAll('[data-email-type]').forEach(input => { input.checked = saved.types[input.dataset.emailType]; });
            toast(error.message);
          } finally { controls.forEach(input => { input.disabled = false; }); }
        };
      }
    }
  } catch (error) {
    if (state.view === view) content.innerHTML = '<div class="empty">Could not load this view. <button class="secondary" id="featureRetry">Retry</button></div>';
    if ($('#featureRetry')) $('#featureRetry').onclick = () => renderFeatureView(view);
  }
}
document.addEventListener('click', async event => {
  const share = event.target.closest('[data-share-location]');
  if (share) {
    const id = share.dataset.shareLocation;
    if (!navigator.geolocation) { toast('Location is unavailable in this browser'); return; }
    navigator.geolocation.getCurrentPosition(async position => {
      try {
        await api('/pickups/' + id + '/location', {
          latitude: position.coords.latitude, longitude: position.coords.longitude
        });
        toast('Live location sharing started for up to 30 minutes');
        const status = document.querySelector('#pickup-location-' + id);
        if (status) status.textContent = 'Sharing location. It expires after 30 minutes or when you stop.';
        if (pickupLocationTimers.has(id)) clearInterval(pickupLocationTimers.get(id));
        const timer = setInterval(() => navigator.geolocation.getCurrentPosition(p =>
          api('/pickups/' + id + '/location', { latitude: p.coords.latitude, longitude: p.coords.longitude })
            .catch(() => clearInterval(timer)), () => clearInterval(timer),
          { enableHighAccuracy: false, timeout: 10000, maximumAge: 15000 }), 20000);
        pickupLocationTimers.set(id, timer);
      } catch (error) { toast(error.message); }
    }, () => toast('Location permission was unavailable'), { enableHighAccuracy: false, timeout: 10000, maximumAge: 15000 });
    return;
  }
  const stopLocation = event.target.closest('[data-stop-location]');
  if (stopLocation) {
    const id = stopLocation.dataset.stopLocation;
    if (pickupLocationTimers.has(id)) clearInterval(pickupLocationTimers.get(id));
    pickupLocationTimers.delete(id);
    try {
      await api('/pickups/' + id + '/location/stop', {});
      const status = document.querySelector('#pickup-location-' + id);
      if (status) status.textContent = 'Location sharing is off.';
      toast('Location sharing stopped');
    } catch (error) { toast(error.message); }
    return;
  }
  const viewLocation = event.target.closest('[data-view-location]');
  if (viewLocation) {
    const id = viewLocation.dataset.viewLocation;
    const status = document.querySelector('#pickup-location-' + id);
    try {
      const result = await api('/pickups/' + id + '/location');
      if (!result.sharing) {
        if (status) status.textContent = 'The other participant is not sharing a current location.';
      } else {
        const loc = result.location;
        if (status) {
          const map = document.createElement('a');
          map.href = 'https://www.openstreetmap.org/?mlat=' + encodeURIComponent(loc.latitude) + '&mlon=' + encodeURIComponent(loc.longitude) + '#map=16/' + encodeURIComponent(loc.latitude) + '/' + encodeURIComponent(loc.longitude);
          map.target = '_blank'; map.rel = 'noopener noreferrer'; map.textContent = 'Open shared location';
          status.replaceChildren(map, document.createTextNode(' · updated ' + new Date(loc.updatedAt).toLocaleTimeString()));
        }
      }
    } catch (error) { toast(error.message); }
    return;
  }
  const pickup = event.target.closest('[data-pickup]');
  if (pickup) {
    pickup.disabled = true;
    try {
      await api('/pickups/' + pickup.dataset.pickup + '/decision', { status: pickup.dataset.pickupStatus });
      toast('Pickup updated'); renderFeatureView('dashboard');
    } catch (error) { toast(error.message); pickup.disabled = false; }
    return;
  }
  const opened = event.target.closest('[data-notification-open]');
  if (opened) {
    try { await api('/notifications/' + opened.dataset.notificationOpen + '/read', {}); updateAlertCount(); }
    catch (error) { toast(error.message); }
    return;
  }
  const read = event.target.closest('[data-notification-read]');
  const retry = event.target.closest('[data-email-retry]');
  if (read || retry) {
    const button = read || retry;
    button.disabled = true;
    try {
      await api('/notifications/' + (read ? read.dataset.notificationRead + '/read' : retry.dataset.emailRetry + '/retry-email'), {});
      updateAlertCount(); renderFeatureView('notifications');
    } catch (error) { toast(error.message); button.disabled = false; }
    return;
  }
  const button = event.target.closest('[data-decision]');
  if (!button) return;
  button.disabled = true;
  try {
    await api('/claims/' + button.dataset.claim + '/decision', { status: button.dataset.decision });
    toast('Claim updated'); renderFeatureView('claims');
  } catch (error) { toast(error.message); button.disabled = false; }
});

let eventStream;
let eventMember;
let browseMap;
let imageExtractor;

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
    '<button class="secondary" id="locate">Use my location</button><span class="sub" id="mapHint">Map tiles are provided by OpenStreetMap.</span></div>' +
    '<div id="browseMap" class="map-panel large-map" aria-label="Map of reports"></div><div id="mapResults" class="map-results"></div>';
  if (typeof L === 'undefined') { $('#mapResults').textContent = 'Map unavailable.'; return; }
  browseMap = L.map('browseMap').setView([20, 0], 2);
  addTiles(browseMap);
  const pins = state.reports.filter(r => !r.archived && LostLinkMatching.hasPin(r));
  const layer = L.layerGroup().addTo(browseMap);
  let center = null, centerMarker;
  function draw() {
    const radius = Number($('#radius').value);
    const rows = pins.map(r => ({ report: r, km: center ? LostLinkMatching.distanceKm(center, r) : null }))
      .filter(row => !center || !radius || row.km <= radius).sort((a, b) => (a.km ?? 0) - (b.km ?? 0));
    layer.clearLayers();
    rows.forEach(({ report: r }) => {
      const popup = document.createElement('div');
      const label = document.createElement('strong'); label.textContent = r.title;
      const button = document.createElement('button'); button.textContent = 'View report'; button.dataset.detail = r.id;
      popup.append(label, document.createElement('br'), button);
      L.marker([r.latitude, r.longitude]).bindPopup(popup).addTo(layer);
    });
    $('#mapResults').innerHTML = rows.length ? rows.map(({ report: r, km }) =>
      '<button class="secondary" data-detail="' + r.id + '">' + escapeHtml(r.title) +
      (km === null ? '' : ' · ' + km.toFixed(1) + ' km') + '</button>').join('') :
      '<div class="empty">No pinned reports in this area. Reporters can add an approximate pin when publishing.</div>';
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
  eventStream.addEventListener('notification', () => { updateAlertCount(); toast('New LostLink notification'); });
}
async function updateAlertCount() {
  if (!state.user) return;
  try {
    const rows = await api('/notifications');
    const count = rows.filter(r => !r.read).length;
    $('#alertCount').textContent = count;
    $('#alertCount').hidden = !count;
  } catch (_) {}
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
      const rows = await api('/notifications');
      if (state.view !== view) return;
      content.innerHTML = '<div class="section-head"><h2>Notifications</h2><button class="secondary" id="markRead">Mark all read</button></div>' +
        (rows.length ? rows.map(r => '<article class="feature-row"><strong>' + (r.read ? '' : '● ') +
          escapeHtml(r.message) + '</strong><p class="sub">' + escapeHtml(r.createdAt) + '</p>' +
          '<button class="link-button" data-detail="' + r.reportId + '">View report</button></article>').join('') :
          '<div class="empty">No notifications yet.</div>');
      $('#markRead').onclick = async () => {
        try { await api('/notifications/read', {}); updateAlertCount(); renderFeatureView(view); }
        catch (error) { toast(error.message); }
      };
    } else {
      const stats = await api('/stats');
      const preferences = state.user ? await api('/preferences') : null;
      if (state.view !== view) return;
      content.innerHTML = '<div class="section-head"><div><h2>Community dashboard</h2><p class="sub">Activity across LostLink.</p></div></div>' +
        '<div class="stats-grid">' + [['Total reports', stats.total], ['Active lost', stats.lost],
          ['Active found', stats.found], ['Resolved', stats.resolved]].map(([label, value]) =>
          '<div class="stat"><strong>' + Number(value) + '</strong><span>' + label + '</span></div>').join('') + '</div>' +
        (preferences ? '<article class="feature-row"><h3>Email notifications</h3><label class="check-label">' +
          '<input type="checkbox" id="emailPreference" ' + (preferences.emailNotifications ? 'checked' : '') +
          '> Email me about matches, claims and messages when mail is configured</label></article>' : '');
      if ($('#emailPreference')) $('#emailPreference').onchange = async event => {
        try { await api('/preferences', { emailNotifications: event.target.checked }); toast('Preference saved'); }
        catch (error) { event.target.checked = !event.target.checked; toast(error.message); }
      };
    }
  } catch (error) {
    if (state.view === view) content.innerHTML = '<div class="empty">Could not load this view. <button class="secondary" id="featureRetry">Retry</button></div>';
    if ($('#featureRetry')) $('#featureRetry').onclick = () => renderFeatureView(view);
  }
}
document.addEventListener('click', async event => {
  const button = event.target.closest('[data-decision]');
  if (!button) return;
  button.disabled = true;
  try {
    await api('/claims/' + button.dataset.claim + '/decision', { status: button.dataset.decision });
    toast('Claim updated'); renderFeatureView('claims');
  } catch (error) { toast(error.message); button.disabled = false; }
});

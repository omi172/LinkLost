(function (root) {
  function distanceKm(a, b) {
    const rad = n => n * Math.PI / 180;
    const x = Math.sin(rad(b.latitude - a.latitude) / 2) ** 2 +
      Math.cos(rad(a.latitude)) * Math.cos(rad(b.latitude)) * Math.sin(rad(b.longitude - a.longitude) / 2) ** 2;
    return 6371 * 2 * Math.asin(Math.sqrt(Math.min(1, x)));
  }
  function hasPin(r) { return Number.isFinite(r.latitude) && Number.isFinite(r.longitude); }
  function words(value) { return new Set(String(value || '').toLowerCase().split(/[^\p{L}\p{N}]+/u).filter(w => w.length >= 3)); }
  function overlap(a, b) { return [...a].filter(w => b.has(w)).length; }
  function score(a, b) {
    if (a.id === b.id || a.kind === b.kind || a.resolved || b.resolved || a.archived || b.archived) return 0;
    let result = a.category === b.category ? 40 : 0;
    const days = Math.abs(Date.parse(a.date) - Date.parse(b.date)) / 86400000;
    result += days <= 7 ? 20 : days <= 30 ? 10 : 0;
    result += Math.min(20, overlap(words(a.title + ' ' + a.description), words(b.title + ' ' + b.description)) * 5);
    if (hasPin(a) && hasPin(b)) {
      const km = distanceKm(a, b);
      result += km <= 5 ? 20 : km <= 25 ? 10 : 0;
    } else if (overlap(words(a.location), words(b.location))) result += 15;
    return result;
  }
  function cosine(a, b) {
    if (a.length !== b.length || !a.length) return 0;
    let dot = 0, x = 0, y = 0;
    for (let i = 0; i < a.length; i++) { dot += a[i] * b[i]; x += a[i] ** 2; y += b[i] ** 2; }
    return x && y ? dot / Math.sqrt(x * y) : 0;
  }
  const result = { distanceKm, hasPin, score, cosine };
  if (typeof module !== 'undefined' && module.exports) module.exports = result;
  else root.LostLinkMatching = result;
})(typeof globalThis !== 'undefined' ? globalThis : this);

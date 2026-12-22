const test = require('node:test');
const assert = require('node:assert/strict');
const { distanceKm, hasPin, score, cosine } = require('../src/main/resources/static/matching.js');

test('distance and coordinate detection', () => {
  assert.equal(distanceKm({ latitude: 0, longitude: 0 }, { latitude: 0, longitude: 0 }), 0);
  assert.ok(distanceKm({ latitude: 0, longitude: 0 }, { latitude: 0, longitude: 1 }) > 111);
  assert.equal(hasPin({ latitude: null, longitude: null }), false);
  assert.equal(hasPin({ latitude: 0, longitude: 0 }), true);
});
test('matches favor opposite report types with shared details', () => {
  const a = { id: 1, kind: 'LOST', category: 'Bags', date: '2026-01-01', title: 'Blue bag', description: 'Canvas bag', location: 'Central station' };
  const b = { ...a, id: 2, kind: 'FOUND' };
  assert.ok(score(a, b) >= 70);
  assert.equal(score(a, a), 0);
  assert.equal(score(a, { ...b, archived: true }), 0);
});
test('cosine handles identical and empty vectors', () => {
  assert.ok(Math.abs(cosine([1, 2], [1, 2]) - 1) < 1e-9);
  assert.equal(cosine([], []), 0);
});

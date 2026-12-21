const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const vm = require('node:vm');
const path = require('node:path');

const source = fs.readFileSync(path.join(__dirname, '../src/main/resources/static/app.js'), 'utf8');
const apiSource = source.slice(source.indexOf('async function api('), source.indexOf('function toast('));

function createApi(responses) {
  let calls = 0;
  const context = {
    fetch: async () => {
      const response = responses[calls++];
      if (!response) throw new Error('Unexpected request');
      return { status: response.status, ok: response.status < 400, json: async () => response.body };
    },
    setTimeout: callback => callback()
  };
  vm.runInNewContext(apiSource + '; this.api = api;', context);
  return { api: context.api, calls: () => calls };
}

test('retries temporary report failures', async () => {
  const client = createApi([{ status: 503 }, { status: 200, body: [] }]);
  assert.equal((await client.api('/reports')).length, 0);
  assert.equal(client.calls(), 2);
});

test('does not retry a write', async () => {
  const client = createApi([{ status: 503 }]);
  await assert.rejects(client.api('/reports', { title: 'Test' }));
  assert.equal(client.calls(), 1);
});

test('does not retry a normal request error', async () => {
  const client = createApi([{ status: 400, body: { detail: 'Invalid request' } }]);
  await assert.rejects(client.api('/reports'), /Invalid request/);
  assert.equal(client.calls(), 1);
});

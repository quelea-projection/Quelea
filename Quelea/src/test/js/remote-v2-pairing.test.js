// Run with: node --test src/test/js/remote-v2-pairing.test.js
const { test } = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const vm = require('node:vm');

function client() {
  const elements = new Map();
  const context = vm.createContext({
    document: {
      addEventListener() {},
      getElementById(id) {
        if (!elements.has(id)) elements.set(id, { value: '', textContent: '', hidden: false });
        return elements.get(id);
      },
    },
    window: { addEventListener(name, callback) { context[name] = callback; } },
    navigator: { language: 'en' },
    localStorage: { getItem() { return null; } },
    setInterval(callback) { context.timer = callback; return 1; },
    clearInterval() {}, setTimeout, clearTimeout,
  });
  vm.runInContext(fs.readFileSync('server/v2/app.js', 'utf8'), context);
  vm.runInContext('setupPairing()', context);
  return { context, elements, exec: code => vm.runInContext(code, context) };
}

test('signing out stops heartbeat, reconnect and media timers', () => {
  const c = client();
  c.exec(`const stopped = [];
    clearInterval = id => stopped.push(id); clearTimeout = id => stopped.push(id);
    showPairing = () => {}; resetNotices = () => {}; resetSchedule = () => {};
    pingTimer = 1; pongTimer = 2; reconnectTimer = 3; mediaPoll = 4;
    saveToken('old'); signedOut('');`);
  assert.deepEqual(Array.from(c.exec('stopped')), [1, 2, 3, 4]);
});

test('an old tab cannot remove a newer token from shared storage', () => {
  const c = client();
  c.exec(`let stored = 'old';
    localStorage.getItem = () => stored;
    localStorage.removeItem = () => { stored = null; };
    token = 'old'; stored = 'new'; saveToken(null);`);
  assert.equal(c.exec('stored'), 'new');
});

test('an old unauthorized response cannot sign out a newly paired browser', async () => {
  const c = client();
  c.exec(`let finishOld;
    showApp = () => {}; showPairing = () => {}; resetNotices = () => {}; resetSchedule = () => {};
    fetch = url => url.endsWith('/pair')
      ? Promise.resolve({ ok: true, status: 200, json: async () => ({ token: 'new' }) })
      : new Promise(resolve => { finishOld = resolve; });
    saveToken('old');
    const pending = api.get('/state').catch(e => e);
    handleMessage({ type: 'device.revoked' });
    $('pair-code').value = 'ABC234';`);
  await c.elements.get('pair-form').onsubmit({ preventDefault() {} });
  assert.equal(c.exec('token'), 'new');
  c.exec(`finishOld({ status: 401, ok: false, json: async () => ({ error: { code: 'unauthorized' } }) })`);
  await c.exec('pending');
  assert.equal(c.exec('token'), 'new');
});

test('an old unpair response cannot sign out a newly paired browser', async () => {
  const c = client();
  c.exec(`let finishOld;
    showApp = () => {}; showPairing = () => {}; closeDrawer = () => {};
    resetNotices = () => {}; resetSchedule = () => {}; const confirm = () => true;
    fetch = url => url.endsWith('/pair')
      ? Promise.resolve({ ok: true, status: 200, json: async () => ({ token: 'new' }) })
      : new Promise(resolve => { finishOld = resolve; });
    saveToken('old');`);
  const unpair = c.elements.get('unpair').onclick();
  c.exec(`handleMessage({ type: 'device.revoked' }); $('pair-code').value = 'ABC234';`);
  await c.elements.get('pair-form').onsubmit({ preventDefault() {} });
  assert.equal(c.exec('token'), 'new');
  c.exec(`finishOld({ status: 200, ok: true, json: async () => ({ revoked: 'old' }) })`);
  await unpair;
  assert.equal(c.exec('token'), 'new');
});

test('an unauthorized response still signs out its own pairing', async () => {
  const c = client();
  c.exec(`showPairing = () => {}; resetNotices = () => {}; resetSchedule = () => {};
    fetch = async () => ({ status: 401, ok: false });
    saveToken('current');`);
  await c.exec("api.get('/state').catch(e => e)");
  assert.equal(c.exec('token'), null);
});

test('code pairing reports storage failure and keeps the browser unpaired', async () => {
  const c = client();
  c.exec("$('pair-code').value = 'ABC234'");
  c.exec(`request = async () => { throw new ApiError(503, 'pairing_not_saved', 'error'); }`);
  await c.elements.get('pair-form').onsubmit({ preventDefault() {} });
  assert.match(c.elements.get('pair-error').textContent, /could not save.*new pairing code/i);
  assert.equal(c.exec('token'), null);
});

test('approval storage failure stops polling without saving a token', async () => {
  const c = client();
  c.exec(`request = async (method, path) => method === 'POST'
    ? { id: 'request1', expiresIn: 60 }
    : { status: 'storage_error', device: null }`);
  await c.elements.get('pair-ask').onclick();
  await c.context.timer();
  await c.context.timer();
  assert.match(c.elements.get('pair-error').textContent, /could not save the pairing/i);
  assert.equal(c.exec('pairRequest'), null);
  assert.equal(c.elements.get('pair-waiting').hidden, true);
  assert.equal(c.exec('token'), null);
});

test('an approval request blocks code pairing until cancellation completes', async () => {
  const c = client();
  c.exec(`const calls = [];
    let finishCreate, finishCancel;
    request = (method, path) => {
      calls.push(method + ' ' + path);
      if (method === 'POST' && path === '/pair/requests') return new Promise(r => { finishCreate = r; });
      if (method === 'DELETE') return new Promise(r => { finishCancel = r; });
      throw new Error('Unexpected request');
    };
    $('pair-code').value = 'ABC234';`);
  const create = c.elements.get('pair-ask').onclick();
  await c.elements.get('pair-form').onsubmit({ preventDefault() {} });
  await c.elements.get('pair-ask').onclick();
  assert.deepEqual(Array.from(c.exec('calls')), ['POST /pair/requests']);
  assert.equal(c.elements.get('pair-submit').disabled, true);
  c.exec("finishCreate({ id: 'request1', expiresIn: 60 })");
  await create;
  await c.elements.get('pair-form').onsubmit({ preventDefault() {} });
  const cancel = c.elements.get('pair-ask-cancel').onclick();
  await c.elements.get('pair-form').onsubmit({ preventDefault() {} });
  assert.deepEqual(Array.from(c.exec('calls')), ['POST /pair/requests', 'DELETE /pair/requests/request1']);
  c.exec('finishCancel({})');
  await cancel;
  assert.equal(c.elements.get('pair-submit').disabled, false);
  assert.equal(c.exec('pairRequest'), null);
});

test('code pairing blocks duplicate submissions and approval requests', async () => {
  const c = client();
  c.exec(`const calls = [];
    let finishCode;
    request = (method, path) => {
      calls.push(method + ' ' + path);
      return new Promise(r => { finishCode = r; });
    };
    showApp = () => {};
    $('pair-code').value = 'ABC234';`);
  const submit = c.elements.get('pair-form').onsubmit({ preventDefault() {} });
  await c.elements.get('pair-form').onsubmit({ preventDefault() {} });
  await c.elements.get('pair-ask').onclick();
  assert.deepEqual(Array.from(c.exec('calls')), ['POST /pair']);
  c.exec("finishCode({ token: 'code-token' })");
  await submit;
  assert.equal(c.exec('token'), 'code-token');
});

test('failed cancellation keeps the request active so it can be retried', async () => {
  const c = client();
  c.exec(`let attempts = 0;
    request = async method => {
      if (method === 'POST') return { id: 'request1', expiresIn: 60 };
      if (++attempts === 1) throw new ApiError(503, 'revocation_not_saved', 'failed');
      return {};
    };`);
  await c.elements.get('pair-ask').onclick();
  await c.elements.get('pair-ask-cancel').onclick();
  assert.equal(c.exec('pairRequest.id'), 'request1');
  assert.equal(c.elements.get('pair-submit').disabled, true);
  await c.context.timer();
  await c.context.timer();
  assert.equal(c.exec('attempts'), 1, 'no polling after cancellation fails');
  await c.elements.get('pair-ask-cancel').onclick();
  assert.equal(c.exec('pairRequest'), null);
  assert.equal(c.elements.get('pair-submit').disabled, false);
});

test('leaving during an approval poll revokes a claimed token without signing in', async () => {
  const c = client();
  c.exec(`const calls = [];
    let finishPoll, shown = 0;
    showApp = () => { shown++; };
    request = (method, path, body, raw, tokenOverride) => {
      calls.push([method, path, tokenOverride]);
      if (method === 'POST') return Promise.resolve({ id: 'request1', expiresIn: 60 });
      if (method === 'GET') return new Promise(resolve => { finishPoll = resolve; });
      return Promise.resolve({});
    };`);
  await c.elements.get('pair-ask').onclick();
  await c.context.timer();
  const poll = c.context.timer();
  const leave = c.context.pagehide();
  c.exec("finishPoll({ status: 'approved', device: { token: 'claimed-token' } })");
  await poll;
  await leave;
  assert.equal(c.exec('shown'), 0);
  assert.equal(c.exec('token'), null);
  assert.deepEqual(Array.from(c.exec('calls[2]')), ['DELETE', '/devices/me', 'claimed-token']);
});

test('cancellation is unavailable while an approval poll is in flight', async () => {
  const c = client();
  c.exec(`const calls = [];
    let finishPoll;
    request = (method, path) => {
      calls.push(method);
      if (method === 'POST') return Promise.resolve({ id: 'request1', expiresIn: 60 });
      if (method === 'GET') return new Promise(r => { finishPoll = r; });
      return Promise.resolve({});
    };`);
  await c.elements.get('pair-ask').onclick();
  await c.context.timer();
  const poll = c.context.timer();
  assert.equal(c.elements.get('pair-ask-cancel').disabled, true);
  await c.elements.get('pair-ask-cancel').onclick();
  assert.deepEqual(Array.from(c.exec('calls')), ['POST', 'GET']);
  c.exec("finishPoll({ status: 'pending' })");
  await poll;
  assert.equal(c.elements.get('pair-ask-cancel').disabled, false);
  await c.elements.get('pair-ask-cancel').onclick();
  assert.deepEqual(Array.from(c.exec('calls')), ['POST', 'GET', 'DELETE']);
});

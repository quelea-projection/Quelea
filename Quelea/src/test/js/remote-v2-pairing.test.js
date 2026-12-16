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
    window: { addEventListener() {} },
    navigator: { language: 'en' },
    localStorage: { getItem() { return null; } },
    setInterval(callback) { context.timer = callback; return 1; },
    clearInterval() {}, setTimeout, clearTimeout,
  });
  vm.runInContext(fs.readFileSync('server/v2/app.js', 'utf8'), context);
  vm.runInContext('setupPairing()', context);
  return { context, elements, exec: code => vm.runInContext(code, context) };
}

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

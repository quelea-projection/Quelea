// Run with: node --test src/test/js/remote-v2-live.test.js
const { test } = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const vm = require('node:vm');

function client() {
  const context = vm.createContext({
    document: { addEventListener() {} },
    navigator: { language: 'en' },
    localStorage: { getItem() { return null; } },
    setTimeout, clearTimeout, setInterval, clearInterval,
  });
  vm.runInContext(fs.readFileSync('server/v2/app.js', 'utf8'), context);
  vm.runInContext(`
    const requests = [];
    const commands = [];
    const list = { children: [], replaceChildren() { this.children = []; }, append(item) { this.children.push(item); } };
    document.getElementById = () => list;
    el = (tag, attributes, ...children) => ({ attributes, children, classList: { toggle() {} } });
    renderLive = () => {};
    scrollToCurrent = () => {};
    api.get = path => new Promise(resolve => requests.push({ path, resolve }));
    api.post = (path, body) => new Promise(resolve => commands.push({ path, body, resolve }));
  `, context);
  return {
    exec: code => vm.runInContext(code, context),
    async flush() { await new Promise(resolve => setImmediate(resolve)); },
  };
}

test('sections only render for the latest request and live item', async () => {
  const c = client();
  c.exec(`applyState({ itemId: 'a', sectionIndex: 0 });
          applyState({ itemId: 'b', sectionIndex: 0 });`);
  c.exec(`requests[1].resolve({ itemId: 'b', sectionIndex: 0, sections: [{ title: 'B', lines: ['B'] }] })`);
  await c.flush();
  assert.equal(c.exec('list.children[0].children[1]'), 'B');
  c.exec(`requests[0].resolve({ itemId: 'a', sectionIndex: 0, sections: [{ title: 'A', lines: ['A'] }] })`);
  await c.flush();
  assert.equal(c.exec('list.children[0].children[1]'), 'B');

  c.exec('loadSections(); loadSections();');
  c.exec(`requests[3].resolve({ itemId: 'b', sectionIndex: 0, sections: [{ title: 'New', lines: ['New'] }] })`);
  await c.flush();
  c.exec(`requests[2].resolve({ itemId: 'b', sectionIndex: 0, sections: [{ title: 'Old', lines: ['Old'] }] })`);
  await c.flush();
  assert.equal(c.exec('list.children[0].children[1]'), 'New');

  c.exec(`handleMessage({ type: 'live.item', seq: 1, data: { itemId: 'c', title: 'C' } })`);
  assert.equal(c.exec('list.children.length'), 0, 'old controls disappear immediately');
  c.exec(`requests[4].resolve({ itemId: 'b', sectionIndex: 0, sections: [{ title: 'B', lines: ['B'] }] })`);
  await c.flush();
  assert.equal(c.exec('list.children.length'), 0, 'response for another item is discarded');
});

test('selection targets its rendered item and old command responses cannot restore it', async () => {
  const c = client();
  c.exec(`applyState({ itemId: 'a', sectionIndex: 0 });
          requests[0].resolve({ itemId: 'a', sectionIndex: 0, sections: [{ title: 'A', lines: ['A'] }] });`);
  await c.flush();
  c.exec('list.children[0].attributes.onclick()');
  assert.equal(c.exec('commands[0].body.itemId'), 'a');
  assert.equal(c.exec('commands[0].body.index'), 0);
  c.exec(`handleMessage({ type: 'live.item', seq: 1, data: { itemId: 'b', title: 'B' } });
          commands[0].resolve({ itemId: 'a', sectionIndex: 0 });`);
  await c.flush();
  assert.equal(c.exec('live.itemId'), 'b');
  assert.equal(c.exec('list.children.length'), 0);
});

test('a section event received during a request stays selected', async () => {
  const c = client();
  c.exec(`applyState({ itemId: 'a', sectionIndex: 0 });
          handleMessage({ type: 'live.section', seq: 1, data: { itemId: 'a', index: 1 } });
          requests[1].resolve({ itemId: 'a', sectionIndex: 1, sections: [
            { title: 'First', lines: ['1'] }, { title: 'Second', lines: ['2'] }
          ] });`);
  await c.flush();
  c.exec(`loadSections();
          handleMessage({ type: 'live.section', seq: 2, data: { itemId: 'a', index: 0 } });
          requests[2].resolve({ itemId: 'a', sectionIndex: 1, sections: [
            { title: 'First', lines: ['1'] }, { title: 'Second', lines: ['2'] }
          ] });`);
  await c.flush();
  assert.equal(c.exec('sections.sectionIndex'), 0);
});

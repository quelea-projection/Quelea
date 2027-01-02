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
    const makeList = () => ({ children: [], replaceChildren() { this.children = []; }, append(item) { this.children.push(item); } });
    const list = makeList();
    const drawer = makeList();
    const elements = new Map([['sections', list], ['schedule', drawer],
      ['notices', makeList()], ['notice-saved', makeList()]]);
    document.getElementById = id => {
      if (!elements.has(id)) elements.set(id, {});
      return elements.get(id);
    };
    el = (tag, attributes, ...children) => ({ attributes, children, classList: { toggle() {} } });
    renderLive = () => {};
    scrollToCurrent = () => {};
    toast = () => {};
    request = (method, path, body) => new Promise((resolve, reject) => {
      (method === 'GET' ? requests : commands).push({ method, path, body, resolve, reject });
    });
    const snapshot = (revision, ...ids) => ({ revision, items: ids.map(id => ({ id, title: id, type: 'song' })) });
    const drawerTitles = () => drawer.children.map(row => row.children[1].children[0]).join(',');
  `, context);
  return {
    exec: code => vm.runInContext(code, context),
    async flush() { await new Promise(resolve => setImmediate(resolve)); },
  };
}

test('removing a notice does not submit the notice form', () => {
  const c = client();
  c.exec(`notices = [{id:'nt_1', text:'Notice'}]; renderNotices();`);
  assert.equal(c.exec("$('notices').children[0].children[1].attributes.type"), 'button');
});

test('controls are unavailable until a connection is ready and after it closes', () => {
  const c = client();
  c.exec(`$('conn').dataset = {};
          setConnection('connecting');`);
  assert.equal(c.exec("$('app-view').inert && $('drawer').inert"), true);
  c.exec("setConnection('online')");
  assert.equal(c.exec("$('app-view').inert || $('drawer').inert"), false);
  c.exec("setConnection('offline')");
  assert.equal(c.exec("$('app-view').inert && $('drawer').inert"), true);
});

test('a seek started on a previous live item is discarded', () => {
  const c = client();
  c.exec(`setupLiveTab();
          applyState({ itemId: 'a', media: { kind: 'video', position: 0.1 } });
          $('media-position').value = '0.75';
          $('media-position').oninput();
          applyState({ itemId: 'b', media: { kind: 'video', position: 0.2 } });
          renderMedia = () => {};
          $('media-position').onchange();`);
  assert.equal(c.exec('commands.length'), 0);
});

test('the seek slider follows whether the current media can seek', () => {
  const c = client();
  c.exec(`$('media-loop').setAttribute = () => {};
          live = { media: { kind: 'video', playing: false, loop: false, position: 0, seekable: false } };
          renderMedia();
          const disabledWhileStopped = $('media-position').disabled;
          live.media.seekable = true;
          renderMedia();
          const disabledWhilePaused = $('media-position').disabled;`);
  assert.equal(c.exec('disabledWhileStopped'), true);
  assert.equal(c.exec('disabledWhilePaused'), false);
});

test('notice events and delayed mutation replies cannot restore obsolete notices', async () => {
  const c = client();
  c.exec(`loadNotices();
          handleMessage({ type: 'notices.changed', seq: 1, data: { notices: [{ id: 'nt_2' }] } });
          requests[0].resolve({ notices: [{ id: 'nt_1', text: 'Old' }], saved: [] });`);
  await c.flush();
  assert.equal(c.exec('notices[0].id'), 'nt_2');
  c.exec(`requests[1].resolve({ notices: [{ id: 'nt_2', text: 'New' }], saved: [] });`);
  await c.flush();
  assert.equal(c.exec('notices[0].id'), 'nt_2');
  c.exec(`removeNotice({ id: 'nt_2' });
          handleMessage({ type: 'notices.changed', seq: 2, data: { notices: [] } });
          requests[2].resolve({ notices: [], saved: [] });`);
  await c.flush();
  c.exec(`commands[0].resolve({ notices: [{ id: 'nt_1', text: 'Obsolete' }], saved: [] });`);
  await c.flush();
  assert.equal(c.exec('notices.length'), 0);
  c.exec(`requests[3].resolve({ notices: [], saved: [] });`);
  await c.flush();
  assert.equal(c.exec('notices.length'), 0);
});

test('notice events remain visible when the subsequent refresh fails', async () => {
  const c = client();
  c.exec(`loadNotices();
          requests[0].resolve({ notices: [{ id: 'nt_1', text: 'Old' }], saved: [] });`);
  await c.flush();
  c.exec(`handleMessage({ type: 'notices.changed', seq: 1, data: {
            notices: [{ id: 'nt_2', text: 'New' }] } });`);
  assert.equal(c.exec('notices[0].id'), 'nt_2');
  assert.equal(c.exec("$('notice-count').textContent"), '1');
  c.exec("requests[1].reject(new ApiError(503, 'unavailable', 'Busy'))");
  await c.flush();
  assert.equal(c.exec('notices[0].id'), 'nt_2');
  c.exec(`handleMessage({ type: 'notices.changed', seq: 2, data: { notices: [] } });
          requests[2].reject(new ApiError(503, 'unavailable', 'Busy'));`);
  await c.flush();
  assert.equal(c.exec('notices.length'), 0);
  assert.equal(c.exec("$('notice-count').hidden"), true);
});

test('notice reads from an old connection cannot affect the new session', async () => {
  const c = client();
  c.exec(`loadNotices(); resetNotices(); loadNotices();
          requests[1].resolve({ notices: [{ id: 'nt_new', text: 'New' }], saved: [] });`);
  await c.flush();
  c.exec(`requests[0].resolve({ notices: [{ id: 'nt_old', text: 'Old' }], saved: [] });`);
  await c.flush();
  assert.equal(c.exec('notices[0].id'), 'nt_new');
});

test('sections only render for the latest request and live item', async () => {
  const c = client();
  c.exec(`applyState({ itemId: 'a', sectionIndex: 0 });
          applyState({ itemId: 'b', sectionIndex: 0 });`);
  c.exec(`requests[1].resolve({ itemId: 'b', sectionIndex: 0, sectionsVersion: 'v1', sections: [{ title: 'B', lines: ['B'] }] })`);
  await c.flush();
  assert.equal(c.exec('list.children[0].children[1]'), 'B');
  c.exec(`requests[0].resolve({ itemId: 'a', sectionIndex: 0, sectionsVersion: 'v1', sections: [{ title: 'A', lines: ['A'] }] })`);
  await c.flush();
  assert.equal(c.exec('list.children[0].children[1]'), 'B');

  c.exec('loadSections(); loadSections();');
  c.exec(`requests[3].resolve({ itemId: 'b', sectionIndex: 0, sectionsVersion: 'v2', sections: [{ title: 'New', lines: ['New'] }] })`);
  await c.flush();
  c.exec(`requests[2].resolve({ itemId: 'b', sectionIndex: 0, sectionsVersion: 'v1', sections: [{ title: 'Old', lines: ['Old'] }] })`);
  await c.flush();
  assert.equal(c.exec('list.children[0].children[1]'), 'New');

  c.exec(`handleMessage({ type: 'live.item', seq: 1, data: { itemId: 'c', title: 'C' } })`);
  assert.equal(c.exec('list.children.length'), 0, 'old controls disappear immediately');
  c.exec(`requests[4].resolve({ itemId: 'b', sectionIndex: 0, sectionsVersion: 'v1', sections: [{ title: 'B', lines: ['B'] }] })`);
  await c.flush();
  assert.equal(c.exec('list.children.length'), 0, 'response for another item is discarded');
});

test('selection targets its rendered item and old command responses cannot restore it', async () => {
  const c = client();
  c.exec(`applyState({ itemId: 'a', sectionIndex: 0 });
          requests[0].resolve({ itemId: 'a', sectionIndex: 0, sectionsVersion: 'v1', sections: [{ title: 'A', lines: ['A'] }] });`);
  await c.flush();
  c.exec('list.children[0].attributes.onclick()');
  assert.equal(c.exec('commands[0].body.itemId'), 'a');
  assert.equal(c.exec('commands[0].body.sectionsVersion'), 'v1');
  assert.equal(c.exec('commands[0].body.index'), 0);
  c.exec(`handleMessage({ type: 'live.item', seq: 1, data: { itemId: 'b', title: 'B' } });
          commands[0].resolve({ itemId: 'a', sectionIndex: 0 });`);
  await c.flush();
  assert.equal(c.exec('live.itemId'), 'b');
  assert.equal(c.exec('list.children.length'), 0);
});

test('a late item conflict reloads sections for the current item', async () => {
  const c = client();
  c.exec(`applyState({ itemId: 'a', sectionIndex: 0 });
          requests[0].resolve({ itemId: 'a', sectionIndex: 0, sectionsVersion: 'v1',
            sections: [{ title: 'A', lines: ['A'] }] });`);
  await c.flush();
  c.exec(`list.children[0].attributes.onclick();
          handleMessage({ type: 'live.item', seq: 1, data: { itemId: 'b', title: 'B' } });
          requests.find(r => r.path === '/live/sections' && r !== requests[0]).resolve({
            itemId: 'b', sectionIndex: 0, sectionsVersion: 'v2',
            sections: [{ title: 'B', lines: ['B'] }] });`);
  await c.flush();
  assert.equal(c.exec('list.children[0].children[1]'), 'B');
  c.exec(`commands[0].reject(new ApiError(409, 'live_item_changed', 'changed'));`);
  await c.flush();
  c.exec(`requests.find(r => r.path === '/state').resolve({ itemId: 'b', sectionIndex: 0 });`);
  await c.flush();
  c.exec(`requests.filter(r => r.path === '/live/sections').at(-1).resolve({
            itemId: 'b', sectionIndex: 0, sectionsVersion: 'v2',
            sections: [{ title: 'B', lines: ['B'] }] });`);
  await c.flush();
  assert.equal(c.exec('list.children[0].children[1]'), 'B');
});

test('edited sections clear old controls and discard old section responses', async () => {
  const c = client();
  c.exec(`applyState({ itemId: 'a', sectionIndex: 0 });
          requests[0].resolve({ itemId: 'a', sectionIndex: 0, sectionsVersion: 'v1',
            sections: [{ title: 'Old', lines: ['Old'] }] });`);
  await c.flush();
  c.exec(`loadSections();
          handleMessage({ type: 'live.sections', seq: 1, data: { itemId: 'a', sectionsVersion: 'v2' } });`);
  assert.equal(c.exec('list.children.length'), 0, 'stale controls disappear before the new response');
  c.exec(`requests[1].resolve({ itemId: 'a', sectionIndex: 0, sectionsVersion: 'v1',
            sections: [{ title: 'Old', lines: ['Old'] }] });
          requests[2].resolve({ itemId: 'a', sectionIndex: 0, sectionsVersion: 'v2',
            sections: [{ title: 'New', lines: ['New'] }] });`);
  await c.flush();
  assert.equal(c.exec('list.children[0].children[1]'), 'New');
  c.exec('list.children[0].attributes.onclick()');
  assert.equal(c.exec('commands[0].body.sectionsVersion'), 'v2');
});

test('a rejected stale selection clears the controls and reloads sections', async () => {
  const c = client();
  c.exec(`applyState({ itemId: 'a', sectionIndex: 0 });
          requests[0].resolve({ itemId: 'a', sectionIndex: 0, sectionsVersion: 'v1',
            sections: [{ title: 'Old', lines: ['Old'] }] });`);
  await c.flush();
  c.exec(`list.children[0].attributes.onclick();
          commands[0].reject(new ApiError(409, 'live_sections_changed', 'changed'));`);
  await c.flush();
  assert.equal(c.exec('list.children.length'), 0);
  c.exec(`requests[1].resolve({ itemId: 'a', sectionIndex: 0, sectionsVersion: 'v2',
            sections: [{ title: 'New', lines: ['New'] }] });`);
  await c.flush();
  assert.equal(c.exec('list.children[0].children[1]'), 'New');
});

test('replacing a live item with the same occurrence ID clears its old controls', async () => {
  const c = client();
  c.exec(`applyState({ itemId: 'a', sectionIndex: 0 });
          requests[0].resolve({ itemId: 'a', sectionIndex: 0, sectionsVersion: 'v1',
            sections: [{ title: 'Old', lines: ['Old'] }] });`);
  await c.flush();
  c.exec(`handleMessage({ type: 'live.item', seq: 1, data: { itemId: 'a', title: 'Replaced' } });`);
  assert.equal(c.exec('list.children.length'), 0);
  c.exec(`requests[1].resolve({ itemId: 'a', sectionIndex: 0, sectionsVersion: 'v2',
            sections: [{ title: 'New', lines: ['New'] }] });`);
  await c.flush();
  assert.equal(c.exec('list.children[0].children[1]'), 'New');
});

test('a section event received during a request stays selected', async () => {
  const c = client();
  c.exec(`applyState({ itemId: 'a', sectionIndex: 0 });
          handleMessage({ type: 'live.section', seq: 1, data: { itemId: 'a', index: 1 } });
          requests[1].resolve({ itemId: 'a', sectionIndex: 1, sectionsVersion: 'v1', sections: [
            { title: 'First', lines: ['1'] }, { title: 'Second', lines: ['2'] }
          ] });`);
  await c.flush();
  c.exec(`loadSections();
          handleMessage({ type: 'live.section', seq: 2, data: { itemId: 'a', index: 0 } });
          requests[2].resolve({ itemId: 'a', sectionIndex: 1, sectionsVersion: 'v1', sections: [
            { title: 'First', lines: ['1'] }, { title: 'Second', lines: ['2'] }
          ] });`);
  await c.flush();
  assert.equal(c.exec('sections.sectionIndex'), 0);
});

test('a delayed state read cannot undo a newer live item event', async () => {
  const c = client();
  c.exec(`applyState({ itemId: 'a', title: 'A', sectionIndex: 0 });
          refreshState();
          handleMessage({ type: 'live.item', seq: 1, data: { itemId: 'b', title: 'B' } });
          requests[2].resolve({ itemId: 'b', sectionIndex: 0, sectionsVersion: 'v1', sections: [{ title: 'B', lines: ['B'] }] });`);
  await c.flush();
  c.exec(`requests[1].resolve({ itemId: 'a', title: 'A', sectionIndex: 0 })`);
  await c.flush();
  assert.equal(c.exec('live.itemId'), 'b');
  assert.equal(c.exec('live.title'), 'B');
  assert.equal(c.exec('list.children[0].children[1]'), 'B');
});

test('later state responses win even when requests overlap', async () => {
  const c = client();
  c.exec(`applyState({ itemId: 'a', sectionIndex: 0 }); refreshState(); refreshState();
          requests[2].resolve({ itemId: 'b', sectionIndex: 0 });`);
  await c.flush();
  c.exec(`requests[1].resolve({ itemId: 'a', sectionIndex: 0 })`);
  await c.flush();
  assert.equal(c.exec('live.itemId'), 'b');
  c.exec(`refreshState(); refreshState(); requests[4].resolve({ itemId: 'c', sectionIndex: 0 });`);
  await c.flush();
  c.exec(`requests[5].resolve({ itemId: 'd', sectionIndex: 0 })`);
  await c.flush();
  assert.equal(c.exec('live.itemId'), 'd', 'later responses may still advance state');
});

test('control replies cannot undo screen, section or media events', async () => {
  const c = client();
  c.exec(`applyState({ itemId: 'a', sectionIndex: 0, black: false, media: null });
          setupLiveTab();
          $('next').onclick();
          handleMessage({ type: 'live.section', seq: 1, data: { itemId: 'a', index: 1 } });
          commands[0].resolve({ itemId: 'a', sectionIndex: 0, black: false, media: null });`);
  await c.flush();
  assert.equal(c.exec('live.sectionIndex'), 1);
  c.exec(`$('toggle-black').onclick();
          handleMessage({ type: 'live.screen', seq: 2, data: { black: true } });
          commands[1].resolve({ itemId: 'a', sectionIndex: 1, black: false, media: null });`);
  await c.flush();
  assert.equal(c.exec('live.black'), true);
  c.exec(`$('next').onclick();
          handleMessage({ type: 'live.media', seq: 3, data: { itemId: 'a', media: { kind: 'timer', playing: true } } });
          commands[2].resolve({ itemId: 'a', sectionIndex: 1, black: true, media: null });`);
  await c.flush();
  assert.equal(c.exec('live.media.playing'), true);
});

test('a failed newer request does not suppress an older successful response', async () => {
  const c = client();
  c.exec(`applyState({ itemId: 'a', sectionIndex: 0 });
          refreshState(); refreshState().catch(() => {});
          requests[2].reject(new Error('offline'));`);
  await c.flush();
  c.exec(`requests[1].resolve({ itemId: 'b', sectionIndex: 0 })`);
  await c.flush();
  assert.equal(c.exec('live.itemId'), 'b');
});

test('a command completing after a newer read requests a fresh state', async () => {
  const c = client();
  c.exec(`applyState({ itemId: 'a', sectionIndex: 0 }); setupLiveTab();
          $('next-item').onclick(); refreshState();
          requests[1].resolve({ itemId: 'a', sectionIndex: 0 });`);
  await c.flush();
  c.exec(`commands[0].resolve({ itemId: 'b', sectionIndex: 0 })`);
  await c.flush();
  assert.equal(c.exec('live.itemId'), 'a', 'the older request must not overwrite the newer read');
  assert.equal(c.exec('requests[2].path'), '/state');
  c.exec(`requests[2].resolve({ itemId: 'b', sectionIndex: 0 })`);
  await c.flush();
  assert.equal(c.exec('live.itemId'), 'b', 'the fresh read reflects the completed command');
});

test('a reconnect snapshot and sign-out invalidate outstanding responses', async () => {
  const c = client();
  c.exec(`setConnection = () => {}; loadSchedule = () => {}; loadNotices = () => {}; showPairing = () => {};
          applyState({ itemId: 'a', sectionIndex: 0 }); refreshState();
          handleMessage({ type: 'snapshot', seq: 5, data: { itemId: 'b', sectionIndex: 0 } });
          requests[1].resolve({ itemId: 'a', sectionIndex: 0 });`);
  await c.flush();
  assert.equal(c.exec('live.itemId'), 'b');
  c.exec(`refreshState(); signedOut(''); requests[3].resolve({ itemId: 'b', sectionIndex: 0 });`);
  await c.flush();
  assert.equal(c.exec('live'), null);
});

test('out-of-order schedule reads keep the highest revision and the latest live marker at that revision', async () => {
  const c = client();
  c.exec(`loadSchedule(); loadSchedule();
          requests[1].resolve(snapshot(2, 'A', 'B'));`);
  await c.flush();
  c.exec(`requests[0].resolve(snapshot(1, 'A'))`);
  await c.flush();
  assert.equal(c.exec('drawerTitles()'), 'A,B');

  c.exec(`loadSchedule();
          handleMessage({ type: 'live.item', seq: 1, data: { itemId: 'B' } });
          const current = snapshot(2, 'A', 'B');
          current.items[1].live = true;
          requests[3].resolve(current);`);
  await c.flush();
  c.exec(`requests[2].resolve(snapshot(2, 'A', 'B'))`);
  await c.flush();
  assert.equal(c.exec('drawer.children[1].attributes.class'), 'live');
});

test('preview changes refresh the schedule at the same revision and discard older reads', async () => {
  const c = client();
  c.exec(`loadSchedule();
          const firstPreview = snapshot(2, 'A', 'B');
          firstPreview.items[0].preview = true;
          requests[0].resolve(firstPreview);`);
  await c.flush();
  c.exec(`loadSchedule();
          handleMessage({ type: 'schedule.changed', seq: 1, data: { revision: 2 } });
          requests[1].resolve(firstPreview);`);
  await c.flush();
  assert.equal(c.exec('drawer.children[0].attributes.class'), 'preview');
  c.exec(`const secondPreview = snapshot(2, 'A', 'B');
          secondPreview.items[1].preview = true;
          requests[2].resolve(secondPreview);`);
  await c.flush();
  assert.equal(c.exec('drawer.children[0].attributes.class'), '');
  assert.equal(c.exec('drawer.children[1].attributes.class'), 'preview');
});

test('schedule reads, adds and moves use the server revision regardless of request order', async () => {
  const c = client();
  c.exec(`loadSchedule(); requests[0].resolve(snapshot(1, 'A', 'B'))`);
  await c.flush();
  c.exec(`drawer.children[1].children[2].attributes.onclick();
          addToSchedule({ songId: 'C' }); loadSchedule();
          requests[1].resolve(snapshot(4, 'B', 'A', 'C', 'D'));`);
  assert.equal(c.exec('commands[0].path'), '/schedule/items/B/move?ifRevision=1');
  await c.flush();
  c.exec(`commands[1].resolve({ schedule: snapshot(3, 'B', 'A', 'C') });
          commands[0].resolve({ schedule: snapshot(2, 'B', 'A') });`);
  await c.flush();
  assert.equal(c.exec('drawerTitles()'), 'B,A,C,D');

  c.exec(`addToSchedule({ songId: 'E' }); loadSchedule(); loadSchedule();
          requests[2].resolve(snapshot(4, 'B', 'A', 'C', 'D'));`);
  await c.flush();
  c.exec(`commands[2].resolve({ schedule: snapshot(5, 'B', 'A', 'C', 'D', 'E') });`);
  await c.flush();
  assert.equal(c.exec('drawerTitles()'), 'B,A,C,D,E', 'an earlier request can carry a newer revision');
  c.exec(`requests[3].resolve(snapshot(4, 'B', 'A', 'C', 'D'))`);
  await c.flush();
  assert.equal(c.exec('drawerTitles()'), 'B,A,C,D,E', 'a delayed read cannot undo a successful edit');
});

test('a recovery read cannot undo a schedule change announced over the socket', async () => {
  const c = client();
  c.exec(`loadSchedule(); requests[0].resolve(snapshot(1, 'A'))`);
  await c.flush();
  c.exec(`run(() => Promise.reject(new ApiError(0, 'outcome_unknown', 'unknown')))`);
  await c.flush();
  c.exec(`const recovery = requests.findLast(r => r.path === '/schedule');
          handleMessage({ type: 'schedule.changed', seq: 1, data: { revision: 3 } });
          recovery.resolve(snapshot(2, 'A', 'B'));`);
  await c.flush();
  assert.equal(c.exec('drawerTitles()'), 'A', 'wait for the announced revision');
  c.exec(`requests.at(-1).resolve(snapshot(3, 'A', 'C'))`);
  await c.flush();
  assert.equal(c.exec('drawerTitles()'), 'A,C');
});

test('a fresh connection can start at a lower schedule revision and ignores replies from the old session', async () => {
  const c = client();
  c.exec(`setConnection = () => {}; loadNotices = () => {}; showPairing = () => {};
          loadSchedule(); requests[0].resolve(snapshot(9, 'Old'));`);
  await c.flush();
  c.exec(`addToSchedule({ songId: 'Late' });
          handleMessage({ type: 'snapshot', seq: 0, data: { scheduleRevision: 0 } });
          requests[1].resolve(snapshot(0, 'New'));`);
  await c.flush();
  c.exec(`commands[0].resolve({ schedule: snapshot(10, 'Old', 'Late') });`);
  await c.flush();
  assert.equal(c.exec('drawerTitles()'), 'New');
  c.exec(`loadSchedule(); signedOut(''); requests[2].resolve(snapshot(1, 'New'));`);
  await c.flush();
  assert.equal(c.exec('drawerTitles()'), '');
});

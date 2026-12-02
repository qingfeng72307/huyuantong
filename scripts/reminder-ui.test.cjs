// Exercise the shipped WebView logic with a delayed native bridge, without Android or accounts.
const { test } = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const vm = require('node:vm');
const source = fs.readFileSync(path.join(__dirname, '../app/src/main/assets/web/app.js'), 'utf8');
const flush = () => new Promise(resolve => setImmediate(resolve));

function app() {
  const requests = [], storage = new Map();
  let now = Date.parse('2026-09-07T00:00:00+08:00');
  class Clock extends Date {
    constructor(...args) { super(...(args.length ? args : [now])); }
    static now() { return now; }
  }
  const node = { addEventListener() {}, classList: { add() {}, remove() {} } };
  const bridge = { api(route, body, id) { requests.push({ route, body: JSON.parse(body || '{}'), id }); } };
  const context = vm.createContext({
    window: { Android: bridge }, Android: bridge, Date: Clock,
    document: { getElementById() { return node; } },
    setTimeout() {}, clearTimeout() {},
    localStorage: { getItem(k) { return storage.get(k) || null; }, setItem(k, v) { storage.set(k, v); }, removeItem(k) { storage.delete(k); } }
  });
  const marker = source.indexOf('  // 启动');
  assert.ok(marker > 0, 'startup boundary must be present');
  vm.runInContext(source.slice(0, marker) + `
    window.test = { saveCustom, loadCustom, restoreCustom, actualWeek, currentWeek, loadTimetable,
      setTerm(start, confirmed) { TERM_START = start; state.status = { termConfirmed: confirmed }; },
      setCached() { state.tab = 'me'; state.tt = { slots: [] }; }
    };
  })();`, context);
  return { ui: context.window.test, requests,
    at(date) { now = Date.parse(date); },
    reply(request, data, ok = true) { context.window.__api(request.id, { ok, data, error: 'offline' }); }
  };
}

test('week calibration respects campus midnight, preterm days and confirmation', () => {
  const a = app();
  a.ui.setTerm('2026-09-07', false); assert.equal(a.ui.actualWeek(), 0);
  a.ui.setTerm('2026-09-07', true);
  a.at('2026-09-06T23:59:59+08:00'); assert.equal(a.ui.actualWeek(), 0);
  a.at('2026-09-13T23:59:59+08:00'); assert.equal(a.ui.actualWeek(), 1);
  a.at('2026-09-14T00:00:00+08:00'); assert.equal(a.ui.actualWeek(), 2);
});

test('rapid edits serialize native writes and deleting the last course sends an empty list', async () => {
  const a = app();
  a.ui.saveCustom([{ courseName: '数学' }]); a.ui.saveCustom([]);
  await flush(); assert.equal(a.requests.length, 1);
  assert.ok(a.requests[0].body.customSlots[0].id);
  a.reply(a.requests[0], { saved: true }); await flush();
  assert.equal(a.requests.length, 2);
  assert.deepEqual(a.requests[1].body.customSlots, []);
  a.reply(a.requests[1], { saved: true }); await flush();
});

test('a slow restore does not overwrite a newer local edit', async () => {
  const a = app();
  const restoring = a.ui.restoreCustom(); await flush();
  a.ui.saveCustom([{ courseName: '新课程' }]); await flush();
  a.reply(a.requests[0], [{ courseName: '旧课程' }]); await restoring;
  assert.equal(a.ui.loadCustom()[0].courseName, '新课程');
});

test('native write failure preserves local data and subsequent edits can retry', async () => {
  const a = app();
  a.ui.saveCustom([{ courseName: '数学' }]); await flush();
  a.reply(a.requests[0], null, false); await flush();
  const list = a.ui.loadCustom(), id = list[0].id;
  list[0].classroom = 'B'; a.ui.saveCustom(list); await flush();
  assert.equal(a.requests[1].body.customSlots[0].id, id);
  assert.equal(a.requests[1].body.customSlots[0].classroom, 'B');
});

test('explicit timetable refresh reaches the native fetch instead of cached data', async () => {
  const a = app(); a.ui.setCached();
  a.ui.loadTimetable(true); await flush();
  assert.equal(a.requests[0].route, '/timetable');
  assert.equal(a.requests[0].body.refresh, true);
});


test('restoring after a failed native write retries without discarding unsaved edits', async () => {
  const a = app();
  a.ui.saveCustom([{ courseName: '未保存的新课程' }]); await flush();
  a.reply(a.requests[0], null, false); await flush();
  const restoring = a.ui.restoreCustom(); await flush();
  assert.equal(a.requests[1].route, '/updateWidgetData');
  a.reply(a.requests[1], null, false); await restoring;
  assert.equal(a.ui.loadCustom()[0].courseName, '未保存的新课程');
  assert.equal(a.requests.length, 2);
});

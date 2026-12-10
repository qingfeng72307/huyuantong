const {test} = require('node:test');
const assert = require('node:assert/strict');
const UI = require('../app/src/main/assets/web/ui-model.js');
const periods = Array.from({length:12}, (_,i) => ({s:`${String(8+i).padStart(2,'0')}:00`,e:`${String(8+i).padStart(2,'0')}:45`}));
const slot = (overrides = {}) => ({courseName:'测试课程',weekday:1,start:1,end:2,weeks:[1,3],...overrides});
const at = text => Date.parse(text + '+08:00');
test('summary uses campus time, current week and complete multi-period duration', () => {
  const slots = [slot(),slot({courseName:'下一门',start:4,end:4}),slot({weekday:2}),slot({weeks:[2]})];
  assert.equal(UI.daily(slots,1,at('2026-09-07T07:59:00'),periods,true).kind,'next');
  assert.equal(UI.daily(slots,1,at('2026-09-07T08:45:00'),periods,true).kind,'ongoing');
  assert.equal(UI.daily(slots,1,at('2026-09-07T09:45:00'),periods,true).course.courseName,'下一门');
  assert.equal(UI.daily(slots,1,at('2026-09-07T11:45:00'),periods,true).kind,'finished');
  assert.equal(UI.daily(slots,1,at('2026-09-07T11:45:00'),periods,true).items.length,2);
});
test('uncalibrated, preterm and no-class days do not fabricate a next course', () => {
  assert.equal(UI.daily([slot()],1,at('2026-09-07T08:10:00'),periods,false).kind,'uncalibrated');
  assert.equal(UI.daily([slot()],0,at('2026-09-07T08:10:00'),periods,true).kind,'uncalibrated');
  assert.equal(UI.daily([slot()],2,at('2026-09-07T08:10:00'),periods,true).kind,'empty');
  assert.equal(UI.campusClock(Date.parse('2026-09-06T16:00:00Z')).weekday,1);
});
test('invalid periods are excluded and overlapping courses are acknowledged', () => {
  const d = UI.daily([slot(),slot({courseName:'重叠课'}),slot({start:0}),slot({end:13}),slot({weeks:null})],1,at('2026-09-07T08:10:00'),periods,true);
  assert.equal(d.items.length,2); assert.equal(d.concurrent,2);
});
test('privacy handles zero and missing amounts distinctly', () => {
  assert.equal(UI.money(0,false),'0'); assert.equal(UI.money(null,false),'—');
  assert.equal(UI.money('123.45',true),'••••');
});
test('site search normalizes whitespace/case and data is escaped as text', () => {
  assert.equal(UI.matches('aTrust 校外访问','  ATRUST '),true);
  assert.equal(UI.matches('图书馆','水电'),false);
  assert.equal(UI.escape('<img src=x onerror="alert(1)">'), '&lt;img src=x onerror=&quot;alert(1)&quot;&gt;');
});

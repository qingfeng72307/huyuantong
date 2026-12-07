/* Pure presentation decisions, shared by the shipped WebView and Node regression tests. */
(function (root, factory) {
  var model = factory();
  if (typeof module === 'object' && module.exports) module.exports = model;
  else root.CampusUI = model;
})(typeof window === 'object' ? window : this, function () {
  'use strict';
  function escape(value) {
    return String(value == null ? '' : value).replace(/[&<>"']/g, function (c) {
      return { '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c];
    });
  }
  function campusClock(at) {
    var d = new Date(at + 8 * 3600000);
    return { weekday: d.getUTCDay() || 7, minute: d.getUTCHours() * 60 + d.getUTCMinutes(),
      date: (d.getUTCMonth() + 1) + '月' + d.getUTCDate() + '日' };
  }
  function minute(time) { var a = time.split(':'); return +a[0] * 60 + +a[1]; }
  function validSlot(s) {
    return s && Array.isArray(s.weeks) && Number.isInteger(s.weekday) && s.weekday >= 1 && s.weekday <= 7 &&
      Number.isInteger(s.start) && Number.isInteger(s.end) && s.start >= 1 && s.end >= s.start && s.end <= 12;
  }
  function daily(slots, week, at, periods, confirmed) {
    var clock = campusClock(at);
    if (!confirmed || week < 1) return { kind: 'uncalibrated', items: [], clock: clock };
    var items = (slots || []).filter(function (s) {
      return validSlot(s) && s.weekday === clock.weekday && s.weeks.indexOf(week) >= 0;
    }).slice().sort(function (a, b) { return a.start - b.start || a.end - b.end; });
    var ongoing = items.filter(function (s) { return minute(periods[s.start - 1].s) <= clock.minute && minute(periods[s.end - 1].e) > clock.minute; });
    var next = ongoing[0] || items.find(function (s) { return minute(periods[s.start - 1].s) > clock.minute; });
    return { kind: ongoing.length ? 'ongoing' : next ? 'next' : items.length ? 'finished' : 'empty',
      course: next || null, concurrent: ongoing.length, items: items, clock: clock };
  }
  function money(value, hidden) { return hidden ? '••••' : (value == null || value === '' ? '—' : String(value)); }
  function matches(text, query) { return String(text || '').toLocaleLowerCase().indexOf(String(query || '').trim().toLocaleLowerCase()) >= 0; }
  var paths = {
    calendar: '<rect x="3" y="5" width="18" height="16" rx="3"/><path d="M7 3v4m10-4v4M3 11h18M7 15h3m4 0h3"/>',
    wallet: '<rect x="3" y="5" width="18" height="15" rx="3"/><path d="M3 9h18m-6 4h6v4h-6z"/>',
    water: '<path d="M12 2s-7 8-7 13a7 7 0 0 0 14 0c0-5-7-13-7-13z"/>',
    bolt: '<path d="m13 2-9 12h7l-1 8 10-13h-8z"/>',
    shield: '<path d="m12 2 8 4v6c0 5-8 10-8 10S4 17 4 12V6zM8 12l3 3 5-6"/>',
    book: '<path d="M4 19V5a2 2 0 0 1 2-2h13v18H6a2 2 0 0 1 0-4h13M8 7h7m-7 4h5"/>',
    grid: '<rect x="3" y="3" width="7" height="7" rx="2"/><rect x="14" y="3" width="7" height="7" rx="2"/><rect x="3" y="14" width="7" height="7" rx="2"/><rect x="14" y="14" width="7" height="7" rx="2"/>',
    eye: '<path d="M2 12s4-7 10-7 10 7 10 7-4 7-10 7S2 12 2 12z"/><circle cx="12" cy="12" r="3"/>',
    search: '<circle cx="10" cy="10" r="7"/><path d="m15 15 6 6"/>',
    plus: '<path d="M12 5v14M5 12h14"/>',
    palette: '<circle cx="12" cy="12" r="9"/><path d="M12 3v18"/>',
    arrow: '<path d="m9 5 7 7-7 7"/>'
  };
  function icon(name) { return '<svg viewBox="0 0 24 24" aria-hidden="true">' + (paths[name] || paths.grid) + '</svg>'; }
  return { escape: escape, campusClock: campusClock, daily: daily, validSlot: validSlot, money: money, matches: matches, icon: icon };
});

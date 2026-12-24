/* 湖院通 · H5 前端
 * 与原生桥约定：Android.api(path, bodyJson, callbackId) -> window.__api(cb, json)
 */
(function () {
  'use strict';

  var seq = 0, waiting = {}, state = { tab: 'schedule', tt: null, week: null };

  function api(path, body) {
    return new Promise(function (res, rej) {
      if (!window.Android || !Android.api) { rej(new Error('不在 App 内运行')); return; }
      var id = 'c' + (++seq);
      waiting[id] = { res: res, rej: rej };
      Android.api(path, body ? JSON.stringify(body) : '', id);
    });
  }

  var seq2 = 0, waiting2 = {};
  /** 本地能力（导航/扫码/开 App），走 Native 桥 */
  function native(path, body) {
    return new Promise(function (res, rej) {
      if (!window.Native || !Native.api) { rej(new Error('不在 App 内运行')); return; }
      var id = 'n' + (++seq2);
      waiting2[id] = { res: res, rej: rej };
      Native.api(path, body ? JSON.stringify(body) : '', id);
    });
  }

  window.__api = function (id, json) {
    var w = waiting[id] || waiting2[id];
    if (!w) return;
    delete waiting[id]; delete waiting2[id];
    var r;
    try {
      // 原生 evaluateJavascript 是把 JSON 内插进 JS 代码，传过来的已是对象；
      // mock/网页场景传的是字符串。两种都兼容。
      r = (typeof json === 'string') ? JSON.parse(json) : json;
    } catch (e) { w.rej(e); return; }
    if (r && r.ok) w.res(r.data === undefined ? r : r.data);
    else {
      var e2 = new Error((r && r.error) || '请求失败');
      e2.kind = r && r.kind;
      w.rej(e2);
    }
  };

  function toast(msg) {
    var t = document.getElementById('toast');
    t.textContent = msg; t.classList.add('show');
    clearTimeout(t._h);
    t._h = setTimeout(function () { t.classList.remove('show'); }, 2200);
  }

  function esc(s) {
    return String(s == null ? '' : s).replace(/[&<>"']/g, function (c) {
      return { '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c];
    });
  }
  function el(html) {
    var d = document.createElement('div');
    d.innerHTML = html.trim();
    // 多个顶层节点时包一层，保证整个片段都进 DOM；
    // 否则只有第一个节点被加入，后面的（比如表单的密码框）会凭空消失。
    if (d.children.length === 1) return d.firstElementChild;
    var wrap = document.createElement('div');
    while (d.firstChild) wrap.appendChild(d.firstChild);
    return wrap;
  }
  function page() { return document.getElementById('page'); }

  // ---------------- 学期/周次 ----------------

  var TERM_START = null, TERM_WEEKS = 20;

  function dateOfWeek1() {
    if (TERM_START) {
      var d = new Date(TERM_START + 'T00:00:00');
      if (!isNaN(d.getTime())) return d;
    }
    // 兜底：把今天当第 1 周（用户可在「我的」改正）
    var n = new Date(); n.setHours(0, 0, 0, 0);
    return n;
  }

  /** Browsing defaults to week one; reminders require a confirmed calendar. */
  function actualWeek() {
    if (!TERM_START || !(state.status && state.status.termConfirmed)) return 0;
    var start = Date.parse(TERM_START + 'T00:00:00+08:00');
    var campusNow = new Date(Date.now() + 8 * 3600000);
    var today = Date.UTC(campusNow.getUTCFullYear(), campusNow.getUTCMonth(), campusNow.getUTCDate()) - 8 * 3600000;
    var w = Math.floor((today - start) / (7 * 86400000)) + 1;
    return isNaN(w) ? 0 : w;
  }
  function currentWeek() { return Math.max(1, actualWeek()); }

  /** 实际可翻的最大周次：取「学期总周数」和数据里最大周次的最大值 */
  function maxWeek() {
    var m = TERM_WEEKS || 20;
    var tt = state.tt;
    if (tt && tt.slots) {
      tt.slots.forEach(function (s) {
        (s.weeks || []).forEach(function (w) { if (w > m) m = w; });
      });
    }
    return Math.max(m, currentWeek());
  }

  function todayWeekday() { var d = new Date(Date.now() + 8 * 3600000).getUTCDay(); return d === 0 ? 7 : d; }

  // ---------------- 配色 ----------------
  var PALETTE = [
    ['#e3ecff', '#c9dbff'], ['#e6f7ee', '#c6ebd8'], ['#fff2e0', '#ffe0bc'],
    ['#f0e9ff', '#e0d3ff'], ['#e0f4f8', '#c2e8f0'], ['#ffe8ef', '#ffd0dd'],
    ['#eef7d9', '#dcecb8'], ['#f5eaff', '#ead4ff']
  ];
  function colorFor(name) {
    var h = 0; for (var i = 0; i < name.length; i++) h = (h * 31 + name.charCodeAt(i)) & 0xffff;
    return PALETTE[h % PALETTE.length];
  }

  // ---------------- 学习（考试 + 成绩 + 学习通作业，顶部切换） ----------------

  var studyTab = 'cx';

  function drawStudy() {
    var p = page(); p.innerHTML = '';
    p.appendChild(el('<div class="head"><h1>学习</h1></div>'));

    // 顶部切换条（点击切换，页面本身正常上下滚动）
    var seg = el(
      '<div class="segbar">' +
        '<button data-s="cx" class="' + (studyTab === 'cx' ? 'on' : '') + '">作业</button>' +
        '<button data-s="exams" class="' + (studyTab === 'exams' ? 'on' : '') + '">考试安排</button>' +
        '<button data-s="grades" class="' + (studyTab === 'grades' ? 'on' : '') + '">成绩</button>' +
      '</div>'
    );
    p.appendChild(seg);
    seg.querySelectorAll('button').forEach(function (b) {
      b.onclick = function () {
        studyTab = b.dataset.s;
        drawStudy();
      };
    });

    var body = el('<div></div>');
    p.appendChild(body);

    if (studyTab === 'exams') drawExamSection(body);
    else if (studyTab === 'grades') drawGradeSection(body);
    else drawCx(body);
  }

  function drawExamSection(root) {
    if (!state.exams) {
      root.appendChild(el('<div class="card"><p class="sub">加载中…</p></div>'));
      api('/exams', {}).then(function (d) {
        state.exams = d;
        if (state.tab === 'study' && studyTab === 'exams') drawStudy();
      }).catch(function (e) {
        root.innerHTML = '';
        root.appendChild(el('<div class="card"><p class="sub">' + esc(e.message) + '</p></div>'));
      });
      return;
    }

    var d = state.exams;
    root.appendChild(el('<p class="source-note">正方教务 · 考试安排 ' + esc(sourceTime(d.cachedAt)) + '</p>'));
    var items = d.items || [];
    var now = new Date(); now.setHours(0, 0, 0, 0);

    // 按学期分组（xnmc + xqmmc 已合并成 session 字段名不一样，用 session 前缀）
    var groups = {};
    items.forEach(function (e) {
      // session 形如 "2025-2026-2期末考试"；从中抠出学年学期
      var m = (e.session || '').match(/^(\d{4})-(\d{4})-(\d)/);
      var k = m ? (m[1] + '-' + m[2] + ' 第' + m[3] + '学期') : '其他';
      (groups[k] = groups[k] || []).push(e);
    });
    var keys = Object.keys(groups).sort().reverse();

    if (!items.length) {
      root.appendChild(el('<div class="card"><p class="sub">教务系统还没有发布考试安排</p></div>'));
      return;
    }

    keys.forEach(function (k) {
      var list = groups[k];
      // 每个学期一个可折叠卡片
      var future = list.some(function (e) { return new Date(e.date) >= now; });
      var card = el(
        '<div class="card">' +
          '<div class="sechead" data-open="1">' +
            '<div class="main"><div class="t1">' + esc(k) + '</div>' +
              '<div class="t2">' + list.length + ' 场' + (future ? ' · 有待考' : '') + '</div></div>' +
            '<span class="fold">▾</span>' +
          '</div>' +
          '<div class="secbody"></div>' +
        '</div>'
      );
      var bodyEl = card.querySelector('.secbody');
      // 排序：按日期
      list.sort(function (a, b) { return a.date < b.date ? 1 : -1; });
      list.forEach(function (e) { bodyEl.appendChild(examRow(e, new Date(e.date) >= now)); });

      var head = card.querySelector('.sechead');
      head.onclick = function () {
        var open = card.dataset.open !== '0';
        card.dataset.open = open ? '0' : '1';
        bodyEl.style.display = open ? 'none' : '';
        card.querySelector('.fold').textContent = open ? '▸' : '▾';
      };
      root.appendChild(card);
    });
  }

  function drawGradeSection(root) {
    if (!state.grades) {
      root.appendChild(el('<div class="card"><p class="sub">加载中…</p></div>'));
      api('/grades', {}).then(function (d) {
        state.grades = d;
        if (state.tab === 'study' && studyTab === 'grades') drawStudy();
      }).catch(function (e) {
        root.innerHTML = '';
        root.appendChild(el('<div class="card"><p class="sub">' + esc(e.message) + '</p></div>'));
      });
      return;
    }

    var d = state.grades;
    root.appendChild(el('<p class="source-note">正方教务 · 成绩 ' + esc(sourceTime(d.cachedAt)) + '</p>'));
    root.appendChild(el(
      '<div class="card">' +
        '<div style="display:flex;gap:16px">' +
          '<div style="flex:1"><div class="muted">平均绩点 GPA</div>' +
            '<div style="font-size:34px;font-weight:700;color:var(--accent);line-height:1.1">' + esc(d.gpa) + '</div></div>' +
        '</div>' +
      '</div>'
    ));

    var groups = {};
    (d.items || []).forEach(function (i) {
      var k = i.year + ' 第' + i.term + '学期';
      (groups[k] = groups[k] || []).push(i);
    });
    var keys = Object.keys(groups).sort().reverse();

    keys.forEach(function (k) {
      var list = groups[k];
      var card = el(
        '<div class="card">' +
          '<div class="sechead" data-open="1">' +
            '<div class="main"><div class="t1">' + esc(k) + '</div>' +
              '<div class="t2">' + list.length + ' 门</div></div>' +
            '<span class="fold">▾</span>' +
          '</div>' +
          '<div class="secbody"></div>' +
        '</div>'
      );
      var bodyEl = card.querySelector('.secbody');
      list.forEach(function (i) {
        var scoreColor = parseFloat(i.score) >= 60 ? 'var(--accent)' : 'var(--danger)';
        bodyEl.appendChild(el(
          '<div class="row">' +
            '<div class="main"><div class="t1">' + esc(i.courseName) + '</div>' +
              '<div class="t2">' + esc(i.credit) + ' 学分 · 绩点 ' + esc(i.gpa) + '</div></div>' +
            '<div class="val" style="color:' + scoreColor + '">' + esc(i.score) + '</div>' +
          '</div>'
        ));
      });
      var head = card.querySelector('.sechead');
      head.onclick = function () {
        var open = card.dataset.open !== '0';
        card.dataset.open = open ? '0' : '1';
        bodyEl.style.display = open ? 'none' : '';
        card.querySelector('.fold').textContent = open ? '▸' : '▾';
      };
      root.appendChild(card);
    });
  }

  // ---------------- 课表 ----------------

  // 湖州学院作息时间表（用户提供的官方图，2026-11-26 核对）
  var PERIODS = [
    { n: 1,  s: '08:15', e: '08:55' }, { n: 2,  s: '09:00', e: '09:40' },
    { n: 3,  s: '10:00', e: '10:40' }, { n: 4,  s: '10:45', e: '11:25' },
    { n: 5,  s: '11:30', e: '12:10' }, { n: 6,  s: '13:30', e: '14:10' },
    { n: 7,  s: '14:15', e: '14:55' }, { n: 8,  s: '15:15', e: '15:55' },
    { n: 9,  s: '16:00', e: '16:40' }, { n: 10, s: '18:00', e: '18:40' },
    { n: 11, s: '18:45', e: '19:25' }, { n: 12, s: '19:30', e: '20:10' }
  ];
  function hmMin(hhmm) { var a = hhmm.split(':'); return (+a[0]) * 60 + (+a[1]); }
  /** 当前处于第几节（不在任何一节内返回 0） */
  function nowPeriod() {
    var d = new Date(Date.now() + 8 * 3600000);
    var m = d.getUTCHours() * 60 + d.getUTCMinutes();
    for (var i = 0; i < PERIODS.length; i++) {
      if (m >= hmMin(PERIODS[i].s) && m <= hmMin(PERIODS[i].e)) return i + 1;
    }
    return 0;
  }

    function drawSchedule() {
    var p = page();
    var aw = actualWeek();                       // 真实当前周（未开学期可能 <= 0）
    var curWeekShown = aw >= 1 ? aw : 1;         // 未来学期默认显示第 1 周（开学那周）
    var w = state.week == null ? curWeekShown : state.week;
    var MW = maxWeek();

    p.innerHTML = '';

    // 顶栏
    p.appendChild(el(
      '<div class="head">' +
        '<h1>课表</h1><div class="sp"></div>' +
        '<button class="icon-btn" id="btnRefresh" aria-label="刷新">' +
          '<svg viewBox="0 0 24 24"><path d="M20 11a8 8 0 1 0-2.3 5.7"/><path d="M20 5v6h-6"/></svg>' +
        '</button>' +
        (state.tt ? '<button class="icon-btn" id="scheduleAdd" aria-label="添加课程">+</button>' : '') +
      '</div>'
    ));

    document.getElementById('btnRefresh').onclick = function () { loadTimetable(true); };
    var tt = state.tt;
    if (!tt) {
      p.appendChild(el(
        '<div class="empty"><div class="ico">📅</div>' +
        '<h3>还没绑定教务</h3>' +
        '<p>绑定后这里会显示你的课表、成绩和考试安排。<br>数据只存在这台手机上。</p>' +
        '<button class="btn" id="goBind">去绑定学号</button></div>'
      ));
      document.getElementById('goBind').onclick = function () { switchTab('me'); };
      return;
    }

    p.querySelector('#scheduleAdd').onclick = function () {
      showAddCourse(w, todayWeekday(), nowPeriod() || 1);
    };

    var confirmed = !!(state.status && state.status.termConfirmed);
    if (!confirmed) {
      // 该学期还没确认开学日期：不要显示「第 1 周」误导，改为提示去确认
      var warn = el(
        '<div class="hintbox" style="margin:0 0 10px">' +
          '这个学期的开学日期还没设置。请到「我的 → 学期设置」选择本学期开学第一天，' +
          '课表才能正确显示第几周。<button class="mini-btn" id="goConfirmTerm">去设置</button>' +
        '</div>'
      );
      p.appendChild(warn);
      warn.querySelector('#goConfirmTerm').onclick = function () { drawTermSettings(); };
    }

    // 周切换
    var bar = el(
      '<div class="wkbar">' +
        '<button id="prevW">‹</button>' +
        '<div class="t">' + (confirmed ? ('第 ' + w + ' 周 · 共 ' + MW + ' 周') : '学期待确认') + '</div>' +
        '<button id="nextW">›</button>' +
        (confirmed ? '<button id="curW">今天</button>' : '') +
      '</div>'
    );
    p.appendChild(bar);
    bar.querySelector('#prevW').onclick = function () { state.week = Math.max(1, w - 1); drawSchedule(); };
    bar.querySelector('#nextW').onclick = function () { state.week = Math.min(MW, w + 1); drawSchedule(); };
    if (confirmed) bar.querySelector('#curW').onclick = function () { state.week = null; drawSchedule(); };

    // 网格：显式 12 行，表头占第 1 行
    var cols = ['一', '二', '三', '四', '五', '六', '日'];
    var twd = todayWeekday();
    var PD = PERIODS;
    // 🔴 日期必须按「学期开学周一 + (w-1)*7」推算，而不是今天：
    //    这样切到三月开学的下学期，第 1 周就显示 3 月 1 日那周，而不是今天这周。
    var weekDates = [];
    (function () {
      var base = null;
      if (TERM_START && (state.status && state.status.termConfirmed)) {
        base = new Date(TERM_START + 'T00:00:00+08:00');   // 学期第一周的周一
        if (isNaN(base.getTime())) base = null;
      }
      if (!base) {
        // 未确认学期：退回按今天所在周（仅作占位）
        base = new Date(); base.setHours(0, 0, 0, 0);
        var dow = base.getDay() === 0 ? 7 : base.getDay();
        base.setDate(base.getDate() - (dow - 1));
      }
      for (var i = 0; i < 7; i++) {
        var d = new Date(base.getTime() + ((w - 1) * 7 + i) * 86400000);
        weekDates.push((d.getMonth() + 1) + '/' + d.getDate());
      }
    })();

    var html = '<div class="grid">';

    // 表头行：星期 + 日期（显示当前查看的那一周，非本周时日期偏移）
    html += '<div class="dhead"></div>';
    for (var i = 0; i < 7; i++) {
      // 只有「显示的就是真实当前周」时才标今天（未来学期不会误标）
      var isToday = (aw >= 1 && w === aw && (i + 1) === twd);
      var dateStr = weekDates[i];
      html += '<div class="dhead' + (isToday ? ' today' : '') + '" ' +
              'style="grid-column:' + (i + 2) + ';grid-row:1">' +
              '<b>' + cols[i] + '</b><i>' + dateStr + '</i></div>';
    }

    // 节次栏（节号 + 开始/结束时间）+ 空格子
    var np = nowPeriod();
    for (var per = 1; per <= 12; per++) {
      var row = per + 1;
      var t = PD[per - 1];
      var nowCls = (per === np && aw >= 1 && w === aw && twd === todayWeekday()) ? ' nowp' : '';
      html += '<div class="pcol' + nowCls + '" style="grid-column:1;grid-row:' + row + '">' +
              '<b>' + per + '</b><i>' + t.s + '</i><i>' + t.e + '</i></div>';
      for (var d = 1; d <= 7; d++) {
        var isT = (aw >= 1 && w === aw && d === twd);
        html += '<div class="cell' + (isT ? ' today' : '') + '" ' +
                'style="grid-column:' + (d + 1) + ';grid-row:' + row + '"></div>';
      }
    }
    html += '</div>';

    var grid = el(html);
    if (state.lastDir === 'prev') grid.classList.add('anim-prev');
    state.lastDir = null;
    p.appendChild(grid);

    // 填课：教务课表 + 本地自定义课程 合并
    var allSlots = tt.slots.concat(loadCustom());
    allSlots.forEach(function (s) {
      if (s.weekday < 1 || s.weekday > 7) return;
      if (s.weeks.indexOf(w) === -1) return;

      var start = Math.max(1, Math.min(s.start, 12));
      var end = Math.max(start, Math.min(s.end, 12));

      var c = colorFor(s.courseName);
      // 正在上的课：今天 + 当前周 + 当前节次在该课范围内
      var isLive = (aw >= 1 && w === aw && s.weekday === twd &&
                    np >= s.start && np <= s.end);
      var blk = document.createElement('div');
      blk.className = 'blk' + (isLive ? ' live' : '');
      blk.style.gridColumn = (s.weekday + 1);
      blk.style.gridRow = (start + 1) + ' / ' + (end + 2);   // +1 让过表头行，end+2 是开区间
      blk.style.background = 'linear-gradient(180deg,' + c[0] + ',' + c[1] + ')';
      blk.style.margin = '1px';

      var room = (s.classroom || '').split(',')[0];
      var teacher = (s.teacher || '').split(',')[0];
      var span = end - start + 1;
      var tight = span <= 1;   // 单节课放不下三行

      blk.innerHTML =
        (isLive ? '<span class="liveTag">上课中</span>' : '') +
        '<span class="bn">' + esc(s.courseName) + '</span>' +
        (!tight && room ? '<span class="br">' + esc(room) + '</span>' : '') +
        (!tight && span >= 2 && teacher ? '<span class="bt">' + esc(teacher) + '</span>' : '') +
        (s.parity === 'ODD' ? '<span class="par">单</span>' :
         s.parity === 'EVEN' ? '<span class="par">双</span>' : '');

      // 自定义课程：点击编辑、长按删除；教务课程保持 showCourse
      if (s.custom) {
        var pressTimer = null, longPressed = false;
        blk.addEventListener('touchstart', function () {
          longPressed = false;
          pressTimer = setTimeout(function () {
            longPressed = true;
            if (confirm('删除自定义课程「' + s.courseName + '」？')) {
              var cur = loadCustom();
              var ci = cur.findIndex(function (x) {
                return x.courseName === s.courseName && x.weekday === s.weekday && x.start === s.start;
              });
              if (ci >= 0) { cur.splice(ci, 1); saveCustom(cur); }
              pushWidgetData();
              state.tt = null;
              loadTimetable(true);
              toast('已删除');
            }
          }, 600);
        }, {passive: true});
        blk.addEventListener('touchend', function () { clearTimeout(pressTimer); });
        blk.addEventListener('touchmove', function () { clearTimeout(pressTimer); });
        blk.onclick = function () {
          if (longPressed) { longPressed = false; return; }
          showEditCourse(s);
        };
      } else {
        blk.onclick = function () { showCourse(s); };
      }
      grid.appendChild(blk);
    });

    // 双击空白格：手动添加课程
    grid.addEventListener('dblclick', function (e) {
      var cell = e.target.closest('.cell');
      if (!cell) return;
      var d = +cell.dataset.d, per = +cell.dataset.p;
      if (d >= 1 && d <= 7 && per >= 1 && per <= 12) showAddCourse(w, d, per);
    });
    // 给空格子补 data 属性（原渲染只有 style 定位，加 data 供双击定位）
    grid.querySelectorAll('.cell').forEach(function (c2) {
      var col = c2.style.gridColumn, row = c2.style.gridRow;
      c2.dataset.d = (+col) - 1;
      c2.dataset.p = (+row) - 1;
    });

    // 左右滑动切周（跟手，松手翻页）
    attachSwipe(grid);
  }

  var swipe = null;
  function attachSwipe(grid) {
    grid.addEventListener('touchstart', function (e) {
      if (e.touches.length !== 1) { swipe = null; return; }
      var t = e.touches[0];
      swipe = { x: t.clientX, y: t.clientY, t: Date.now(), locked: null };
    }, { passive: true });

    grid.addEventListener('touchmove', function (e) {
      if (!swipe) return;
      var t = e.touches[0];
      var dx = t.clientX - swipe.x, dy = t.clientY - swipe.y;
      if (swipe.locked === null) {
        if (Math.abs(dx) > 8 || Math.abs(dy) > 8) {
          swipe.locked = Math.abs(dx) > Math.abs(dy) * 1.4 ? 'h' : 'v';
        }
      }
    }, { passive: true });

    grid.addEventListener('touchend', function (e) {
      if (!swipe || swipe.locked !== 'h') { swipe = null; return; }
      var t = e.changedTouches[0];
      var dx = t.clientX - swipe.x;
      var fast = (Date.now() - swipe.t) < 250;
      var far = Math.abs(dx) > 60;
      swipe = null;
      if (!far && !fast) return;

      var w = state.week == null ? currentWeek() : state.week;
      var MW = maxWeek();
      if (dx < 0 && w < MW) { state.week = w + 1; state.lastDir = 'next'; drawSchedule(); }       // 左滑：下周
      else if (dx > 0 && w > 1) { state.week = w - 1; state.lastDir = 'prev'; drawSchedule(); }  // 右滑：上周
    });
  }

  /** 手动添加课程（双击空格子触发），存 localStorage，与教务课表合并显示 */
  var CUSTOM_KEY = 'custom_courses_v1';
  function loadCustom() {
    try { return JSON.parse(localStorage.getItem(CUSTOM_KEY) || '[]'); }
    catch (e) { return []; }
  }
  var customSaveQueue = Promise.resolve();
  var customRevision = 0;
  function saveCustom(list) {
    customRevision++;
    localStorage.setItem('custom_courses_dirty', '1');
    list.forEach(function (c) {
      if (!c.id) c.id = 'custom-' + Date.now() + '-' + Math.random().toString(36).slice(2);
      c.custom = true;
    });
    localStorage.setItem(CUSTOM_KEY, JSON.stringify(list));
    pushWidgetData();
  }
  function restoreCustom() {
    var revision = customRevision;
    var ready = localStorage.getItem('custom_courses_dirty') === '1' ? pushWidgetData() : customSaveQueue;
    return ready.then(function () {
      if (localStorage.getItem('custom_courses_dirty') === '1') return null;
      return api('/customCourses', { legacy: loadCustom() });
    }).then(function (list) {
      if (list && revision === customRevision) localStorage.setItem(CUSTOM_KEY, JSON.stringify(list));
    });
  }

  function showAddCourse(week, weekday, period) {
    var mask = el(
      '<div style="position:fixed;inset:0;background:var(--scrim);z-index:220;display:flex;align-items:flex-end">' +
        '<div style="background:var(--card);width:100%;border-radius:20px 20px 0 0;padding:20px 18px calc(20px + env(safe-area-inset-bottom));max-height:86vh;overflow:auto">' +
          '<h2 style="margin:0 0 4px;font-size:18px">添加课程</h2>' +
          '<div class="field"><label for="acDay">星期</label><select id="acDay">' +
            ['一','二','三','四','五','六','日'].map(function (day, i) {
              return '<option value="' + (i+1) + '"' + (weekday === i+1 ? ' selected' : '') + '>周' + day + '</option>';
            }).join('') + '</select></div>' +
          '<div class="field"><label>课程名称</label><input id="acName" placeholder="如：班会"></div>' +
          '<div class="field"><label>地点（可选）</label><input id="acRoom" placeholder="如：5-101"></div>' +
          '<div class="field"><label>教师（可选）</label><input id="acTeacher" placeholder="授课教师"></div>' +
          '<div class="field"><label>备注（可选）</label><input id="acNote" placeholder="备注"></div>' +
          '<div class="field"><label>开始节次</label><input id="acStart" type="number" min="1" max="12" value="' + period + '"></div>' +
          '<div class="field"><label>结束节次</label><input id="acEnd" type="number" min="1" max="12" value="' + period + '"></div>' +
          '<div class="field"><label>周次（如 1-16 或 1-8,10-16 或 每周；留空=每周）</label>' +
            '<input id="acWeeks" placeholder="每周"></div>' +
          '<button class="btn" id="acSave">添加</button>' +
          '<button class="btn ghost" id="acCancel" style="margin-top:10px">取消</button>' +
        '</div></div>'
    );
    document.body.appendChild(mask);
    mask.querySelector('#acCancel').onclick = function () { mask.remove(); };
    mask.onclick = function (e) { if (e.target === mask) mask.remove(); };
    mask.querySelector('#acSave').onclick = function () {
      weekday = +mask.querySelector('#acDay').value;
      var name = mask.querySelector('#acName').value.trim();
      if (!name) { toast('课程名要填'); return; }
      var start = Math.max(1, Math.min(+mask.querySelector('#acStart').value || period, 12));
      var end = Math.max(start, Math.min(+mask.querySelector('#acEnd').value || start, 12));
      var rawW = mask.querySelector('#acWeeks').value.trim() || '1-30周';
      var room = mask.querySelector('#acRoom').value.trim();

      // 用 WeekParser 同款逻辑展开周次（简化版，够用）
      var weeks = [];
      rawW.replace(/每周|all/gi, '1-30').split(',').forEach(function (seg) {
        var m = seg.match(/(\d+)\s*[-–~]\s*(\d+)/);
        if (m) { for (var i = +m[1]; i <= +m[2]; i++) if (i >= 1 && i <= 30) weeks.push(i); }
        else { var one = parseInt(seg, 10); if (one >= 1 && one <= 30) weeks.push(one); }
      });
      if (!weeks.length) for (var i2 = 1; i2 <= 30; i2++) weeks.push(i2);

      var list = loadCustom();
      list.push({
        courseName: name,
        teacher: mask.querySelector('#acTeacher').value.trim(),
        note: mask.querySelector('#acNote').value.trim(),
        classroom: room,
        weekday: weekday, start: start, end: end,
        weeks: weeks, rawZcd: rawW, parity: 'NONE', credit: '', courseType: '自定义'
      });
      saveCustom(list);
      mask.remove();
      toast('已添加');
      drawSchedule();
    };
  }

  /** 编辑自定义课程：预填表单，保存=更新对应记录 */
  function showEditCourse(s0) {
    var mask = el(
      '<div style="position:fixed;inset:0;background:var(--scrim);z-index:220;display:flex;align-items:flex-end">' +
        '<div style="background:var(--card);width:100%;border-radius:20px 20px 0 0;padding:20px 18px calc(20px + env(safe-area-inset-bottom));max-height:86vh;overflow:auto">' +
          '<h2 style="margin:0 0 4px;font-size:18px">编辑课程</h2>' +
          '<p class="muted" style="margin:0 0 14px">星期' + s0.weekday + ' · 第 ' + s0.start + ' 节起</p>' +
          '<div class="field"><label>课程名称</label><input id="ecName" value="' + esc(s0.courseName) + '"></div>' +
          '<div class="field"><label>地点（可选）</label><input id="ecRoom" value="' + esc(s0.classroom || '') + '"></div>' +
          '<div class="field"><label>开始节次</label><input id="ecStart" type="number" min="1" max="12" value="' + s0.start + '"></div>' +
          '<div class="field"><label>结束节次</label><input id="ecEnd" type="number" min="1" max="12" value="' + s0.end + '"></div>' +
          '<div class="field"><label>周次（如 1-16 或 1-8,10-16 或 每周）</label>' +
            '<input id="ecWeeks" value="' + esc(s0.rawZcd || (s0.weeks || []).join(',')) + '"></div>' +
          '<button class="btn" id="ecSave">保存修改</button>' +
          '<button class="btn ghost" id="ecCancel" style="margin-top:10px">取消</button>' +
        '</div></div>'
    );
    document.body.appendChild(mask);
    mask.querySelector('#ecCancel').onclick = function () { mask.remove(); };
    mask.onclick = function (e) { if (e.target === mask) mask.remove(); };
    mask.querySelector('#ecSave').onclick = function () {
      var name = mask.querySelector('#ecName').value.trim();
      if (!name) { toast('课程名要填'); return; }
      var start = Math.max(1, Math.min(+mask.querySelector('#ecStart').value || s0.start, 12));
      var end = Math.max(start, Math.min(+mask.querySelector('#ecEnd').value || start, 12));
      var rawW = mask.querySelector('#ecWeeks').value.trim() || '1-30周';
      var room = mask.querySelector('#ecRoom').value.trim();
      var weeks = [];
      rawW.replace(/每周|all/gi, '1-30').split(',').forEach(function (seg) {
        var m = seg.match(/(\d+)\s*[-–~]\s*(\d+)/);
        if (m) { for (var i = +m[1]; i <= +m[2]; i++) if (i >= 1 && i <= 30) weeks.push(i); }
        else { var one = parseInt(seg, 10); if (one >= 1 && one <= 30) weeks.push(one); }
      });
      if (!weeks.length) for (var i2 = 1; i2 <= 30; i2++) weeks.push(i2);
      var cur = loadCustom();
      var ci = cur.findIndex(function (x) {
        return x.courseName === s0.courseName && x.weekday === s0.weekday && x.start === s0.start;
      });
      if (ci >= 0) {
        cur[ci] = {
          id: cur[ci].id, custom: true,
          courseName: name, teacher: s0.teacher || '', classroom: room,
          weekday: s0.weekday, start: start, end: end,
          weeks: weeks, rawZcd: rawW, parity: 'NONE', credit: '', courseType: '自定义'
        };
        saveCustom(cur);
        mask.remove();
        toast('已保存');
        state.tt = null;
        loadTimetable();
      } else {
        toast('找不到原课程记录');
      }
    };
  }

  /** 删除自定义课程（在课程详情弹层里如果来自自定义，给删除按钮） */
  function maybeDeleteCustom(courseName, weekday) {
    var list = loadCustom();
    var kept = list.filter(function (c) {
      return !(c.courseName === courseName && c.weekday === weekday);
    });
    saveCustom(kept);
    if (kept.length !== list.length) { toast('已删除自定义课程'); drawSchedule(); return true; }
    return false;
  }

  function showCourse(s) {
    var mask = el(
      '<div style="position:fixed;inset:0;background:var(--scrim);z-index:200;display:flex;align-items:flex-end">' +
        '<div style="background:var(--card);width:100%;border-radius:20px 20px 0 0;padding:20px 18px calc(20px + env(safe-area-inset-bottom));max-height:80vh;overflow:auto">' +
          '<h2 style="margin:0 0 12px;font-size:18px">' + esc(s.courseName) + '</h2>' +
          '<div class="row"><div class="main"><div class="t1">教师</div></div><div class="sub">' + esc(s.teacher || '—') + '</div></div>' +
          '<div class="row"><div class="main"><div class="t1">教室</div></div><div class="sub">' + esc(s.classroom || '—') + '</div></div>' +
          '<div class="row"><div class="main"><div class="t1">周次</div></div><div class="sub">' + esc(s.rawZcd || '—') + '</div></div>' +
          '<div class="row"><div class="main"><div class="t1">节次</div></div><div class="sub">' + s.start + '-' + s.end + ' 节</div></div>' +
          '<div class="row"><div class="main"><div class="t1">学分 / 性质</div></div><div class="sub">' + esc(s.credit || '—') + ' · ' + esc(s.courseType || '—') + '</div></div>' +
          (s.courseType === '自定义' ? '<button class="btn" id="editCustom" style="margin-top:6px">编辑这门课</button>' +
          '<button class="btn danger" id="delCustom" style="margin-top:10px">删除这门自定义课</button>' : '') +
          '<button class="btn ghost" style="margin-top:16px" id="closeSheet">关闭</button>' +
        '</div></div>'
    );
    document.body.appendChild(mask);
    mask.querySelector('#closeSheet').onclick = function () { mask.remove(); };
    mask.onclick = function (e) { if (e.target === mask) mask.remove(); };
    var ebtn = mask.querySelector('#editCustom');
    if (ebtn) ebtn.onclick = function () {
      var cur = loadCustom();
      var ci = cur.findIndex(function (x) {
        return x.courseName === s.courseName && x.weekday === s.weekday && x.start === s.start;
      });
      mask.remove();
      if (ci >= 0) editCourseDialog(ci);
      else toast('记录不存在');
    };
    var del = mask.querySelector('#delCustom');
    if (del) del.onclick = function () {
      var cur = loadCustom();
      var ci = cur.findIndex(function (x) {
        return x.courseName === s.courseName && x.weekday === s.weekday && x.start === s.start;
      });
      if (ci >= 0) { cur.splice(ci, 1); saveCustom(cur); }
      mask.remove();
      toast('已删除');
      state.tt = null;
      loadTimetable(true);
    };
  }

  // ---------------- 考试 ----------------

  function drawExams() {
    var p = page(); p.innerHTML = '';
    p.appendChild(el('<div class="head"><h1>考试</h1></div>'));

    if (!state.exams) {
      p.appendChild(el('<div class="card"><p class="sub">加载中…</p></div>'));
      loadExams(); return;
    }

    var items = state.exams.items || [];
    // 只显示今天及以后，且默认隐藏超期补考
    var now = new Date(); now.setHours(0, 0, 0, 0);
    var future = items.filter(function (e) { return new Date(e.date) >= now; });
    var past = items.filter(function (e) { return new Date(e.date) < now; });

    if (future.length === 0 && past.length === 0) {
      p.appendChild(el('<div class="empty"><div class="ico">📝</div><h3>没有考试安排</h3><p>教务系统还没有发布考试信息</p></div>'));
      return;
    }

    if (future.length) {
      var card = el('<div class="card"><h2>即将到来</h2></div>');
      future.forEach(function (e) { card.appendChild(examRow(e, true)); });
      p.appendChild(card);
    }
    if (past.length) {
      var c2 = el('<div class="card"><h2>已结束 ' + past.length + ' 场</h2></div>');
      past.slice(0, 5).forEach(function (e) { c2.appendChild(examRow(e, false)); });
      p.appendChild(c2);
    }

    // 学习通作业也放在这一页 —— 都是「要交的东西」
    drawCx(p);
  }

  function examRow(e, hot) {
    var d = new Date(e.date);
    var md = (d.getMonth() + 1) + '月' + d.getDate() + '日';
    return el(
      '<div class="row">' +
        '<div style="width:56px;text-align:center;flex:none">' +
          '<div style="font-size:15px;font-weight:700;' + (hot ? 'color:var(--accent)' : 'color:var(--faint)') + '">' + md + '</div>' +
          '<div class="muted">' + esc(e.startTime) + '</div>' +
        '</div>' +
        '<div class="main">' +
          '<div class="t1">' + esc(e.courseName) + '</div>' +
          '<div class="t2">' + esc(e.classroom) + ' · 座位 ' + esc(e.seat) + '</div>' +
        '</div>' +
      '</div>'
    );
  }

  // ---------------- 服务（校内网站 + 生活服务） ----------------

  function sourceTime(at) {
    if (!Number.isFinite(at) || at <= 0) return '';
    return new Date(at).toLocaleString('zh-CN', {
      timeZone: 'Asia/Shanghai', month: 'numeric', day: 'numeric',
      hour: '2-digit', minute: '2-digit', hour12: false
    }) + ' 更新';
  }

  function amountLabel(value, unit) {
    if (value == null || String(value).trim() === '' || !Number.isFinite(Number(value))) return '—';
    return String(value) + ' ' + unit;
  }

  function drawServices() {
    subPage = null;
    var p = page();
    p.innerHTML = '<div class="head"><h1>服务</h1><div class="sp"></div><button class="mini-btn" id="privacy">隐藏数值</button></div>';
    var cards = el('<div class="service-list"></div>');
    p.appendChild(cards);
    var privacy = p.querySelector('#privacy');
    function mask(hidden) {
      cards.classList.toggle('masked', hidden);
      privacy.textContent = hidden ? '显示数值' : '隐藏数值';
    }
    mask(localStorage.getItem('serviceValuesHidden') === '1');
    privacy.onclick = function () {
      var hidden = !cards.classList.contains('masked');
      localStorage.setItem('serviceValuesHidden', hidden ? '1' : '0');
      mask(hidden);
    };
    function mini(label, args) {
      return { label: label, open: function () {
        return native('/openAlipayMini', args);
      } };
    }
    function card(title, status, route, format, open, bind, shortcut, cacheRoute, externalBind) {
      cards.appendChild(window.CampusServiceCard({
        title: title, format: format, open: open, bind: bind, shortcut: shortcut, externalBind: externalBind,
        onError: function (e) { toast(e.message); },
        cached: cacheRoute ? function () { return api(cacheRoute, {}); } : null,
        status: function () { return api(status, {}); },
        read: function (force) { return api(route, { refresh: force }); }
      }));
    }
    card('趣智 · 钱包', '/qzStatus', '/qzBills', function (d) {
      return { value: amountLabel(d.wallet, '元'), note: [
        d.last && d.last.time ? '最近消费 ' + d.last.time.slice(5, 16) : '',
        sourceTime(d.cachedAt)
      ].filter(Boolean).join(' · ') };
    }, drawQzPage, function () { drawQzPage(true); },
      mini('开阀', { appId: '2018090661238647', page: 'pages/index/index', fallback: 'https://ur.alipay.com/_VGY4M41BEGBk4R3OaMhDA' }), '/qzCache');

    card('U净 · 今日饮水', '/ujingStatus', '/ujingWaterStats', function (d) {
      return { value: amountLabel(d.today && d.today.liters, 'L'), note: [
        d.today && d.today.count != null ? d.today.count + ' 笔订单' : '',
        d.week ? '本周 ' + amountLabel(d.week.liters, 'L') : '',
        d.month ? '本月 ' + amountLabel(d.month.liters, 'L') : '',
        '水量可能含估算', sourceTime(d.cachedAt)
      ].filter(Boolean).join(' · ') };
    }, drawUjingPage, drawUjingLogin,
      mini('接水', { appId: '2021002174638299', page: 'pages/home/home', fallback: 'https://www.wmslz.com/s/6x8yNo516Zw' }));

    card('易校园 · 宿舍水电', '/yxyStatus', '/yxyBalance', function (d) {
      if (d.needRoom) return { value: '待选寝室', note: '' };
      var note = [d.roomName];
      (d.items || []).forEach(function (item) {
        var unit = { '10404': '度', '11202': '吨' }[item.mdtype];
        if (unit) note.push((item.name || '') + ' ' + amountLabel(item.surplus, unit));
      });
      note.push(sourceTime(d.cachedAt));
      return { value: amountLabel(d.total, '元'), note: note.filter(Boolean).join(' · ') };
    }, drawElec, function () {
      return native('/yxyLogin');
    }, null, '/yxyCache', true);

  }

  // ---------------- 工作台 ----------------

  /** 一键教评：列出待评课程并一键提交（每题自动选最高档） */
  function drawTeachEval() {
    subPage = 'eval';
    var p = page(); p.innerHTML = '';
    p.appendChild(el(
      '<div class="head">' +
        '<button class="icon-btn" id="backBtn" aria-label="返回">' +
          '<svg viewBox="0 0 24 24"><path d="M15 18l-6-6 6-6"/></svg>' +
        '</button>' +
        '<h1 style="font-size:19px">一键教评</h1>' +
      '</div>'
    ));
    document.getElementById('backBtn').onclick = function () { drawWorkbench(); };

    var card = el('<div class="card"><p class="sub">正在读取待评价课程…</p></div>');
    p.appendChild(card);

    function render(d) {
      var items = d.items || [];
      var pending = d.pending || 0;
      p.removeChild(card);
      card = el('<div class="card"></div>');
      p.appendChild(card);

      if (!items.length) {
        card.innerHTML = '<p class="sub">教务系统里没有评教任务，或你的账号尚未开放评教。</p>' +
          '<div class="hintbox" style="margin-top:12px">评教通常在每学期末开放，请留意教务通知。</div>';
        return;
      }

      var head = el(
        '<div style="margin-bottom:12px">' +
          '<div style="font-weight:700;font-size:15px;margin-bottom:4px">共 ' + items.length + ' 门课 · 待评 ' + pending + ' 门</div>' +
          '<div class="sub" style="font-size:12px">一键提交会在每道题选最高档评价，评语可留空；提交后不可修改。</div>' +
        '</div>'
      );
      card.appendChild(head);

      if (pending > 0) {
        var btn = el('<button class="btn" id="evalAll">一键评价全部（' + pending + ' 门）</button>');
        card.appendChild(btn);
        btn.onclick = function () {
          if (!confirm('将对 ' + pending + ' 门未评课程全部打最高分并提交，提交后无法修改。确定继续？')) return;
          btn.disabled = true; btn.textContent = '正在提交…';
          api('/evalSubmit', {}).then(function (r) {
            toast('完成：成功 ' + r.done + ' 门' + (r.failed ? '，失败 ' + r.failed + ' 门' : ''));
            drawTeachEval();
          }).catch(function (e) {
            toast(e.message || '提交失败');
            btn.disabled = false; btn.textContent = '一键评价全部（' + pending + ' 门）';
          });
        };
      }

      var list = el('<div style="margin-top:14px"></div>');
      card.appendChild(list);
      var days = { '1': '已提交' };
      items.forEach(function (c) {
        var done = c.tjzt === '1';
        var row = el(
          '<div class="row">' +
            '<div class="main">' +
              '<div class="t1">' + esc(c.courseName) + '</div>' +
              '<div class="t2">' + esc(c.teacher || '') + (c.className ? ' · ' + esc(c.className) : '') + '</div>' +
            '</div>' +
            (done
              ? '<span class="badge dim">已提交</span>'
              : '<button class="mini-btn" data-jxb="' + esc(c.jxbId) + '">评价</button>') +
          '</div>'
        );
        list.appendChild(row);
      });
      list.querySelectorAll('[data-jxb]').forEach(function (b) {
        b.onclick = function () {
          var jxb = this.dataset.jxb;
          this.disabled = true; this.textContent = '提交中…';
          var self = this;
          api('/evalSubmit', { jxbId: jxb }).then(function (r) {
            toast(r.ok ? '已提交' : '提交失败');
            drawTeachEval();
          }).catch(function (e) {
            toast(e.message || '提交失败');
            self.disabled = false; self.textContent = '评价';
          });
        };
      });
    }

    api('/evalList', {}).then(render).catch(function (e) {
      card.innerHTML = '<p class="sub">' + esc(e.message || '读取失败') + '</p>' +
        '<button class="btn" id="evRetry" style="margin-top:10px">重试</button>';
      var r = card.querySelector('#evRetry');
      if (r) r.onclick = function () { drawTeachEval(); };
    });
  }

  function drawWorkbench() {
    var p = page(); p.innerHTML = '';
    p.appendChild(el('<div class="head"><h1>工作台</h1></div>'));

    // 网络状态条（aTrust/校园网检测，从服务页移入）
    var netbar = el('<div class="netbar" id="netBar">正在检测网络…</div>');
    p.appendChild(netbar);
    native('/netStatus').then(function (d) {
      var bar2 = document.getElementById('netBar');
      if (!bar2) return;
      var cls = d.state === 'CAMPUS' ? 'ok' : (d.state === 'TUNNEL' ? 'ok' : 'warn');
      bar2.className = 'netbar ' + cls;
      bar2.innerHTML = '<b>' + esc(d.detail) + '</b>' +
        (d.hint ? '<span>' + esc(d.hint) + '</span>' : '');
    }).catch(function () {
      var bar2 = document.getElementById('netBar');
      if (bar2) bar2.className = 'netbar warn';
      if (bar2) bar2.textContent = '网络状态未知';
    });

    // 校内网站（aTrust 置顶）
    var siteCard = el('<div class="card"></div>');
    p.appendChild(siteCard);

    var code = el(
      '<div class="row linkrow" style="border-top:0">' +
        '<div class="semoji">🚪</div>' +
        '<div class="main"><div class="t1">进校码</div>' +
          '<div class="t2">出入校二维码 · 校内支付</div></div>' +
        '<div class="chev">›</div>' +
      '</div>'
    );
    code.onclick = function () {
      native('/openSite', {
        url: 'https://ca.zjhzu.edu.cn/qrcode/start',
        title: '进校码'
      }).catch(function (e) { toast(e.message); });
    };
    siteCard.appendChild(code);

    var at = el(
      '<div class="row linkrow">' +
        '<div class="semoji">🔐</div>' +
        '<div class="main"><div class="t1">aTrust 校外访问</div>' +
          '<div class="t2">连接校园网隧道</div></div>' +
        '<div class="chev">›</div>' +
      '</div>'
    );
    at.onclick = function () {
      native('/openAtrust').then(function (r) {
        if (r.opened === 'app') toast('已打开 aTrust');
      }).catch(function (e) { toast(e.message); });
    };
    siteCard.appendChild(at);

    var extra = [];
    native('/sites').then(function (d) {
      (extra.concat(d.items || [])).forEach(function (s) {
        // 「一键教评」改为 App 内直连（不再打开网页版）
        var isEval = (s.name || '').indexOf('一键教评') >= 0;
        var desc = isEval ? '自动读取待评课程并一键提交' : s.desc;
        var row = el(
          '<div class="row linkrow">' +
            '<div class="semoji">' + s.emoji + '</div>' +
            '<div class="main"><div class="t1">' + esc(s.name) + '</div>' +
              '<div class="t2">' + esc(desc) + '</div></div>' +
            '<div class="chev">›</div>' +
          '</div>'
        );
        row.onclick = function () {
          if (isEval) { drawTeachEval(); return; }
          native('/openSite', { url: s.url, title: s.name })
            .catch(function (e) { toast(e.message); });
        };
        siteCard.appendChild(row);
      });
    });
  }

  // ---------------- 趣智校园 ----------------


  /**
   * 趣智校园内嵌卡（生活服务板块）。
   * 未绑定：验证码登录为主（secret 本地推导，无需图形码），密码登录收进折叠。
   * 已绑定：钱包余额 / 一卡通 / 上次用水 / 本周 / 本月 / 明细前 10 条。
   * 后端 Bridge.kt 的 /qz* 接口；协议参考 linyu(MIT) API-qzxy.md。
   * 🔴 只查询。开阀/扣费是资金操作，去官方 App/小程序。
   * 🔴 和官方 App 同账号互相挤下线——失效时引导重新绑定，不自动重试。
   */
  function loadQz(body) {
    api('/qzStatus').then(function (st) {
      if (!st.bound) { qzBindForm(body); return; }
      body.innerHTML = '<p class="sub">查询中…</p>';
      api('/qzBills').then(function (d) { qzPaint(body, d); }).catch(function (e) {
        body.innerHTML = '';
        var msg = (e.kind === 'auth')
          ? (e.message || '趣智登录已失效') + '，重新绑定一次就好。'
          : (e.message || '查询失败');
        body.appendChild(el('<p class="sub">' + esc(msg) + '</p>'));
        var rb = el('<button class="btn ghost" style="margin-top:10px">重新绑定</button>');
        rb.onclick = function () { api('/qzUnbind').then(function () { qzBindForm(body); }); };
        body.appendChild(rb);
      });
    }).catch(function () {
      body.innerHTML = '<p class="sub">趣智状态读取失败</p>';
    });
  }

  /** 绑定表单：验证码（主）+ 密码（折叠备用）。趣智验证码登录没有图形码，
   *  secret 是 MD5(前3位+后4位+"klcx")，本地推导，桥的 /qzSendSms 已算好。 */
  function qzBindForm(body) {
    body.innerHTML = '';
    var head = el(
      '<div style="display:flex;align-items:center;gap:8px;margin-bottom:10px">' +
        '<div class="semoji">🚿</div>' +
        '<div class="main"><div class="t1">趣智校园 · 洗澡热水</div>' +
          '<div class="t2">绑定可查余额，官方端可能需要重新登录。仅开阀可直接用小程序。</div></div>' +
      '</div>'
    );
    body.appendChild(head);

    // 验证码登录（默认显示）
    // 🔴 .field input 自带 width:100%，直接塞进 flex 行会被压缩成小点
    //    （flex 子项默认 min-width:auto，100% 宽的 input 和按钮抢宽度，
    //    input 输到只剩十几像素，点都点不到）。必须 min-width:0 放行收缩，
    //    再给它 flex:1 占满剩余宽度。
    var smsBox = el(
      '<div>' +
        '<div class="field"><label>手机号</label><input id="qzPhone" type="tel" inputmode="numeric" maxlength="11" placeholder="注册趣智的手机号" autocomplete="off"></div>' +
        '<div class="field"><label>短信验证码</label>' +
          '<div style="display:flex;gap:8px;align-items:stretch">' +
            '<input id="qzSms" type="text" inputmode="numeric" maxlength="6" placeholder="手机收到的数字" autocomplete="off" ' +
              'style="flex:1;min-width:0;width:auto;height:46px">' +
            '<button class="btn ghost" id="qzSendSms" style="width:auto;flex-shrink:0;padding:0 16px;height:46px">发送验证码</button>' +
          '</div></div>' +
      '</div>'
    );
    body.appendChild(smsBox);

    var smsBtn = el('<button class="btn">绑定</button>');
    smsBtn.onclick = function () {
      var ph = body.querySelector('#qzPhone').value.trim();
      var code = body.querySelector('#qzSms').value.trim();
      if (!/^1\d{10}$/.test(ph)) { toast('请填 11 位手机号'); return; }
      if (!code) { toast('验证码也要填'); return; }
      smsBtn.disabled = true; smsBtn.textContent = '绑定中…';
      api('/qzBind', { phone: ph, smsCode: code }).then(function () {
        toast('绑定成功'); drawServices();
      }).catch(function (e) {
        toast(e.message || '绑定失败');
        smsBtn.disabled = false; smsBtn.textContent = '绑定';
      });
    };
    body.appendChild(smsBtn);

    // 发验证码：60 秒冷却（趣智 errorCode=53 会拦频繁）
    var sendBtn = body.querySelector('#qzSendSms');
    sendBtn.onclick = function () {
      var ph = body.querySelector('#qzPhone').value.trim();
      if (!/^1\d{10}$/.test(ph)) { toast('先填 11 位手机号'); return; }
      sendBtn.disabled = true;
      api('/qzSendSms', { phone: ph }).then(function () {
        toast('验证码已发出，没注册的手机号会自动注册');
        var left = 60;
        var tick = function () {
          if (left <= 0) { sendBtn.disabled = false; sendBtn.textContent = '发送验证码'; return; }
          sendBtn.textContent = left + 's';
          left--; setTimeout(tick, 1000);
        };
        tick();
      }).catch(function (e) {
        sendBtn.disabled = false;
        toast(e.message || '验证码没发出去');
      });
    };

    // 密码登录（折叠备用）：忘了密码或收不到短信时用
    var pwdToggle = el('<button class="btn ghost" style="margin-top:8px">用密码登录</button>');
    var pwdBox = el(
      '<div style="display:none;margin-top:8px">' +
        '<div class="field"><label>手机号</label><input id="qzPhone2" type="tel" inputmode="numeric" maxlength="11" placeholder="注册趣智的手机号" autocomplete="off"></div>' +
        '<div class="field"><label>密码</label><input id="qzPwd" type="password" placeholder="趣智 App 的登录密码" autocomplete="off"></div>' +
      '</div>'
    );
    body.appendChild(pwdToggle);
    body.appendChild(pwdBox);
    var pwdBtn = el('<button class="btn" style="display:none;margin-top:8px">密码绑定</button>');
    body.appendChild(pwdBtn);
    pwdToggle.onclick = function () {
      var show = pwdBox.style.display === 'none';
      pwdBox.style.display = show ? '' : 'none';
      pwdBtn.style.display = show ? '' : 'none';
      pwdToggle.textContent = show ? '收起密码登录' : '用密码登录';
    };
    pwdBtn.onclick = function () {
      var ph = pwdBox.querySelector('#qzPhone2').value.trim();
      var pw = pwdBox.querySelector('#qzPwd').value;
      if (!/^1\d{10}$/.test(ph) || !pw) { toast('手机号和密码都要填'); return; }
      pwdBtn.disabled = true; pwdBtn.textContent = '绑定中…';
      api('/qzBindPwd', { phone: ph, password: pw }).then(function () {
        toast('绑定成功'); drawServices();
      }).catch(function (e) {
        toast(e.message || '绑定失败');
        pwdBtn.disabled = false; pwdBtn.textContent = '密码绑定';
      });
    };

    body.appendChild(el(
      '<p class="sub" style="margin-top:10px"><span style="color:var(--faint);font-size:11.5px">' +
      '和官方 App 是同一个账号，两边会互相挤下线。开阀扣费请去官方小程序。</span></p>'
    ));
  }

  /** 已绑定视图：余额行 + 上次/本周 + 本月 + 明细 + 解绑 */
  function qzPaint(body, d) {
    body.innerHTML = '';
    var head = el(
      '<div style="display:flex;align-items:center;gap:8px;margin-bottom:10px">' +
        '<div class="semoji">🚿</div>' +
        '<div class="main"><div class="t1">趣智校园 · 洗澡热水</div>' +
          '<div class="t2">已绑定' + (d.phone ? ' · 尾号 ' + esc(String(d.phone).slice(-4)) : '') + '</div></div>' +
      '</div>'
    );
    body.appendChild(head);

    var moneyRow = el(
      '<div style="display:flex;gap:14px;margin-bottom:8px">' +
        '<div style="flex:1"><div class="muted">钱包余额</div>' +
          '<div style="font-size:26px;font-weight:700;color:var(--accent);line-height:1.15">' +
            esc(d.wallet) + '</div></div>' +
        '<div style="flex:1"><div class="muted">本月用水</div>' +
          '<div style="font-size:26px;font-weight:700;line-height:1.15">' +
            '¥' + (d.thisMonth.sum || 0).toFixed(2) + '</div></div>' +
      '</div>'
    );
    body.appendChild(moneyRow);

    // 上次用水 + 本周：有数据才画，没有就一句「还没用过」——
    // 「没数据」和「0 元」是两件事，别画成 ¥0.00。
    var last = d.last || {};
    var week = d.week || {};
    var statBits = [];
    if (last.time) {
      statBits.push('上次 ' + esc(String(last.time).slice(5, 16)) +
        ' · ¥' + esc(last.money));
    } else {
      statBits.push('近期没有用水记录');
    }
    if (week.count > 0) {
      statBits.push('本周 ¥' + (week.sum || 0).toFixed(2) + ' / ' + week.count + ' 次');
    }
    body.appendChild(el('<p class="sub">' + statBits.join('　') + '</p>'));

    if (d.campusCard) {
      body.appendChild(el('<p class="sub">一卡通余额：' + esc(d.campusCard) + ' 元</p>'));
    }
    body.appendChild(el(
      '<p class="sub" style="margin-top:4px">上月 ' + esc(d.lastMonth.label) + '：¥' +
      (d.lastMonth.sum || 0).toFixed(2) + '</p>'
    ));

    (d.items || []).slice(0, 10).forEach(function (i) {
      var time = (i.date || '').slice(5, 16);
      body.appendChild(el(
        '<div class="row"><div class="main"><div class="t1">' + esc(i.desc || '洗澡') + '</div>' +
        '<div class="t2">' + esc(time) + '</div></div>' +
        '<div class="val" style="font-size:14px">¥' + esc(i.money) + '</div></div>'
      ));
    });

    var un = el('<button class="btn danger" style="margin-top:10px">解除绑定</button>');
    un.onclick = function () {
      api('/qzUnbind').then(function () { loadQz(body); toast('已解绑'); });
    };
    body.appendChild(un);
  }

  // ---------------- 宿舍水电（易校园） ----------------

  /**
   * 水电二级页。两种查询模式：
   *   ① 绑定查询：用自己易校园凭证里的绑定房间（默认）
   *   ② 手动选寝：校区→楼栋→楼层→寝室 四级选择，查任意寝室（含室友的）
   * 前提都是要先绑定 shiroJID（官方无网页登录，只能抓包获取）。
   */
  /** 趣智用水明细二级页：月份切换，返回回服务页 */
  function drawQzPage(binding) {
    subPage = 'qz';
    var p = page(); p.innerHTML = '';
    p.appendChild(el(
      '<div class="head">' +
        '<button class="icon-btn" id="backBtn" aria-label="返回">' +
          '<svg viewBox="0 0 24 24"><path d="M15 18l-6-6 6-6"/></svg>' +
        '</button>' +
        '<h1 style="font-size:19px">趣智 · 用水明细</h1>' +
      '</div>'
    ));
    document.getElementById('backBtn').onclick = function () { drawServices(); };
    if (!window.__backQzOrig) {
      window.__backQzOrig = window.__back;
      window.__back = function () {
        if (subPage === 'qz') { drawServices(); return true; }
        return window.__backQzOrig();
      };
    }

    if (binding === true) {
      p.querySelector('h1').textContent = '绑定趣智';
      var form = el('<div class="card"></div>');
      p.appendChild(form);
      qzBindForm(form);
      return;
    }

    // 月份选择条：上月 / 本月 / 自定义（input month）
    var now = new Date();
    function monthStr(d) {
      return d.getFullYear() + '-' + ('0' + (d.getMonth() + 1)).slice(-2);
    }
    var cur = { y: now.getFullYear(), m: now.getMonth() + 1 };
    var prev = { y: now.getMonth() === 0 ? now.getFullYear() - 1 : now.getFullYear(),
                 m: now.getMonth() === 0 ? 12 : now.getMonth() };

    var card = el(
      '<div class="card">' +
        '<div style="display:flex;align-items:center;gap:8px;margin-bottom:10px">' +
          '<button class="mini-btn" id="qzPrev">上个月</button>' +
          '<div style="flex:1;text-align:center;font-weight:700" id="qzMonth"></div>' +
          '<button class="mini-btn" id="qzNext">下个月</button>' +
          '<button class="mini-btn" id="qzRef">刷新</button>' +
        '</div>' +
        '<div id="qzSum" class="muted" style="margin-bottom:6px"></div>' +
        '<div id="qzList"><p class="sub">读取中…</p></div>' +
        '<p class="muted" style="margin-top:8px">开阀/扣费请用官方小程序，这里只读。</p>' +
      '</div>'
    );
    p.appendChild(card);

    var y = cur.y, m = cur.m;
    var QZ_MONTH_KEY = 'qz_month_bills_v1';
    function monthCache() {
      try { return JSON.parse(localStorage.getItem(QZ_MONTH_KEY) || '{}'); }
      catch (e) { return {}; }
    }
    function render(force) {
      var key = y + '-' + ('0' + m).slice(-2);
      document.getElementById('qzMonth').textContent = y + ' 年 ' + m + ' 月';
      var list = document.getElementById('qzList');
      var cache = monthCache();
      // 有缓存就用缓存（切月自动刷新=切到没缓存的月才联网）
      if (!force && cache[key]) {
        paint(cache[key]); return;
      }
      list.innerHTML = '<p class="sub">读取中…</p>';
      document.getElementById('qzSum').textContent = '';
      api('/qzBills', { month: key, refresh: !!force }).then(function (d) {
        cache[key] = d;
        try { localStorage.setItem(QZ_MONTH_KEY, JSON.stringify(cache)); } catch (e) { }
        paint(d);
      }).catch(function (e) {
        list.innerHTML = '<p class="sub">' + esc(e.message || '读取失败') + '</p>';
      });
    }
    function paint(d) {
      var key = y + '-' + ('0' + m).slice(-2);
      var items = (d.items || []).filter(function (i) {
        return (i.date || '').slice(0, 7) === key;
      });
      var sum = 0;
      items.forEach(function (i) { sum += parseFloat(i.money) || 0; });
      document.getElementById('qzSum').textContent =
        items.length + ' 笔 · 合计 ¥' + sum.toFixed(2);
      var list = document.getElementById('qzList');
      list.innerHTML = '';
      if (!items.length) {
        list.appendChild(el('<p class="sub">这个月没有用水记录</p>'));
        return;
      }
      items.forEach(function (i) {
        list.appendChild(el(
          '<div class="row"><div class="main"><div class="t1">' + esc(i.desc || '洗澡') + '</div>' +
          '<div class="t2">' + esc((i.date || '').slice(5, 16)) + '</div></div>' +
          '<div class="val" style="font-size:14px">¥' + esc(i.money) + '</div></div>'
        ));
      });
    }
    document.getElementById('qzPrev').onclick = function () {
      m--; if (m < 1) { m = 12; y--; } render(false);
    };
    document.getElementById('qzNext').onclick = function () {
      if (y === cur.y && m === cur.m) { toast('已经是最新的月份'); return; }
      m++; if (m > 12) { m = 1; y++; } render(false);
    };
    document.getElementById('qzRef').onclick = function () {
      render(true);   // 强制联网
      toast('正在刷新…');
    };
    render(false);
  }

  function drawUjingLogin() {
    subPage = 'ujingLogin';
    var p = page(); p.innerHTML = '';
    p.appendChild(el(
      '<div class="head">' +
        '<button class="icon-btn" id="backBtn" aria-label="返回">' +
          '<svg viewBox="0 0 24 24"><path d="M15 18l-6-6 6-6"/></svg>' +
        '</button>' +
        '<h1 style="font-size:19px">登录 U净</h1>' +
      '</div>'
    ));
    document.getElementById('backBtn').onclick = function () { drawServices(); };
    if (!window.__backUjingOrig) {
      window.__backUjingOrig = window.__back;
      window.__back = function () {
        if (subPage === 'ujingLogin' || subPage === 'ujing') { drawServices(); return true; }
        return window.__backUjingOrig();
      };
    }

    var card = el(
      '<div class="card">' +
        '<div class="field"><label>手机号</label>' +
          '<input id="ujPhone" type="tel" inputmode="numeric" maxlength="11" placeholder="U净注册手机号" autocomplete="off"></div>' +
        '<div class="field"><label>短信验证码</label><div style="display:flex;gap:10px">' +
          '<input id="ujCode" type="tel" inputmode="numeric" maxlength="6" placeholder="6 位验证码" autocomplete="off" style="flex:1">' +
          '<button class="mini-btn" id="ujSms" style="min-width:96px">获取验证码</button></div></div>' +
        '<p class="sub">绑定用于查饮水记录，官方端可能需要重新登录。接水可直接打开 U净小程序。</p>' +
        '<button class="btn" id="ujGo">登录</button>' +
      '</div>'
    );
    p.appendChild(card);

    var counting = false;
    card.querySelector('#ujSms').onclick = function () {
      if (counting) return;
      var phone = card.querySelector('#ujPhone').value.trim();
      if (phone.length !== 11) { toast('请输入 11 位手机号'); return; }
      counting = true;
      var btn = this;
      btn.disabled = true;
      btn.textContent = '发送中…';
      api('/ujingSendSms', { phone: phone }).then(function () {
        toast('已请求发送，短信通常几秒内到达；没收到等 1 分钟再试');
        var n = 60;
        btn.textContent = '60s';
        var timer = setInterval(function () {
          n--;
          btn.textContent = n + 's';
          if (n <= 0) { clearInterval(timer); btn.disabled = false; btn.textContent = '获取验证码'; counting = false; }
        }, 1000);
      }).catch(function (e) {
        toast(e.message || '发送失败');
        btn.disabled = false;
        btn.textContent = '获取验证码';
        counting = false;
      });
    };
    card.querySelector('#ujGo').onclick = function () {
      var code = card.querySelector('#ujCode').value.trim();
      if (!code) { toast('先填验证码'); return; }
      var btn = this;
      btn.disabled = true; btn.textContent = '登录中…';
      api('/ujingLogin', { code: code }).then(function () {
        toast('登录成功');
        drawServices();
      }).catch(function (e) {
        toast(e.message || '登录失败');
        btn.disabled = false; btn.textContent = '登录';
      });
    };
  }

  /**
   * U净用水明细二级页：月份切换（复用趣智那套骨架），缓存优先 + 手动刷新。
   * 数据结构：/ujingWaterStats 返回当月订单（含 liters/money/time）。
   */
  function drawUjingPage() {
    subPage = 'ujing';
    var p = page(); p.innerHTML = '';
    p.appendChild(el(
      '<div class="head">' +
        '<button class="icon-btn" id="backBtn" aria-label="返回">' +
          '<svg viewBox="0 0 24 24"><path d="M15 18l-6-6 6-6"/></svg>' +
        '</button>' +
        '<h1 style="font-size:19px">U净 · 用水明细</h1>' +
      '</div>'
    ));
    document.getElementById('backBtn').onclick = function () { drawServices(); };
    if (!window.__backUjingOrig) {
      window.__backUjingOrig = window.__back;
      window.__back = function () {
        if (subPage === 'ujing' || subPage === 'ujingLogin') { drawServices(); return true; }
        return window.__backUjingOrig();
      };
    }

    var now = new Date();
    var cur = { y: now.getFullYear(), m: now.getMonth() + 1 };
    var y = cur.y, m = cur.m;
    var UJ_CACHE_KEY = 'ujing_month_stats_v1';
    var lastData = null;   // 最近一次联网结果（含全部订单，切月只做本地过滤）

    var card = el(
      '<div class="card">' +
        '<div style="display:flex;align-items:center;gap:8px;margin-bottom:10px">' +
          '<button class="mini-btn" id="ujPrev">上个月</button>' +
          '<div style="flex:1;text-align:center;font-weight:700" id="ujMonth"></div>' +
          '<button class="mini-btn" id="ujNext">下个月</button>' +
          '<button class="mini-btn" id="ujRef">刷新</button>' +
        '</div>' +
        '<div id="ujSum" class="muted" style="margin-bottom:6px"></div>' +
        '<div id="ujList"><p class="sub">读取中…</p></div>' +
        '<p class="muted" style="margin-top:8px">水量按费率 0.3 元/L 由金额反推，可能有 ±2% 误差；开阀/充值请用官方 App。</p>' +
      '</div>'
    );
    p.appendChild(card);

    function monthCache() {
      try { return JSON.parse(localStorage.getItem(UJ_CACHE_KEY) || '{}'); }
      catch (e) { return {}; }
    }
    function key() { return y + '-' + ('0' + m).slice(-2); }

    function render(force) {
      document.getElementById('ujMonth').textContent = y + ' 年 ' + m + ' 月';
      var list = document.getElementById('ujList');
      var cache = monthCache();
      // 🔴 缓存里的数据若不含当前查看月份的任何订单，视为需要联网补拉
      //    （原生 waterStats 现在返回 4 个月全量，items 本地按月过滤）
      if (!force && cache[key()]) {
        var cachedItems = cache[key()].items || [];
        var hasMonth = cachedItems.some(function (o) {
          var t = new Date(o.time);
          return t.getFullYear() === y && (t.getMonth() + 1) === m;
        });
        if (hasMonth || cachedItems.length === 0) { paint(cache[key()]); return; }
        force = true;   // 缓存里没有这个月的数据 → 联网补
      }
      if (lastData) { paint(lastData); }   // 有数据先画着
      list.innerHTML = '<p class="sub">读取中…</p>';
      api('/ujingWaterStats', { refresh: !!force }).then(function (d) {
        lastData = d;
        cache[key()] = d;
        try { localStorage.setItem(UJ_CACHE_KEY, JSON.stringify(cache)); } catch (e) { }
        paint(d);
      }).catch(function (e) {
        list.innerHTML = '<p class="sub">' + esc(e.message || '读取失败') + '</p>';
      });
    }
    function paint(d) {
      var k = key();
      var items = (d.items || []).filter(function (o) {
        var t = new Date(o.time);
        return t.getFullYear() === y && (t.getMonth() + 1) === m;
      });
      var liters = 0, money = 0;
      items.forEach(function (o) { liters += parseFloat(o.liters) || 0; money += parseFloat(o.money) || 0; });
      document.getElementById('ujSum').textContent =
        items.length + ' 笔 · ' + liters.toFixed(2) + ' L（可能含估算） · ¥' + money.toFixed(2);
      var list = document.getElementById('ujList');
      list.innerHTML = '';
      if (!items.length) {
        list.appendChild(el('<p class="sub">这个月没有取水记录</p>'));
        return;
      }
      items.forEach(function (o) {
        var t = new Date(o.time);
        var timeStr = ('0' + (t.getMonth() + 1)).slice(-2) + '-' + ('0' + t.getDate()).slice(-2) + ' ' +
          ('0' + t.getHours()).slice(-2) + ':' + ('0' + t.getMinutes()).slice(-2);
        list.appendChild(el(
          '<div class="row"><div class="main"><div class="t1">' + esc(o.device || '饮水机') +
            ' <span class="muted" style="font-size:11px">' + esc(o.status || '') + '</span></div>' +
            '<div class="t2">' + esc(timeStr) + '</div></div>' +
          '<div class="val" style="font-size:14px">¥' + esc(o.money) + '</div></div>'
        ));
      });
    }
    document.getElementById('ujPrev').onclick = function () {
      m--; if (m < 1) { m = 12; y--; } render(false);
    };
    document.getElementById('ujNext').onclick = function () {
      if (y === cur.y && m === cur.m) { toast('已经是最新的月份'); return; }
      m++; if (m > 12) { m = 1; y++; } render(false);
    };
    document.getElementById('ujRef').onclick = function () {
      render(true);
      toast('正在刷新…');
    };
    render(false);
  }

  function drawElec() {
    subPage = 'elec';
    var p = page(); p.innerHTML = '';
    p.appendChild(el(
      '<div class="head">' +
        '<button class="icon-btn" id="backBtn" aria-label="返回">' +
          '<svg viewBox="0 0 24 24"><path d="M15 18l-6-6 6-6"/></svg>' +
        '</button>' +
        '<h1 style="font-size:19px">寝室水电费</h1>' +
      '</div>'
    ));
    document.getElementById('backBtn').onclick = function () { drawServices(); };
    if (!window.__backElecOrig) {
      window.__backElecOrig = window.__back;
      window.__back = function () {
        if (subPage === 'elec') { drawServices(); return true; }
        return window.__backElecOrig();
      };
    }

    var card = el('<div class="card"><div id="elecBody"><p class="sub">读取中…</p></div></div>');
    p.appendChild(card);
    var body = card.querySelector('#elecBody');

    function elecCard(bound, at) {
      body.innerHTML = '';
      if (!bound) {
        body.appendChild(el(
          '<p class="sub" style="margin-bottom:12px">用<b>易校园 App 的手机号 + 短信验证码</b>登录，' +
          '和官方 App 同一个账号。查询使用已绑定的会话。仅缴费可直接打开易校园。</p>'
        ));
        var b = el('<button class="btn">登录易校园</button>');
        b.onclick = function () {
          native('/yxyLogin').then(function () {
            toast('登录完成后回到这里刷新');
            api('/yxyStatus').then(function (st2) { elecCard(st2.bound, st2.at); });
          }).catch(function (e) { toast(e.message); });
        };
        body.appendChild(b);
        return;
      }

      // 已绑定：余额视图
      renderBalance(body);
    }

    function renderBalance(body) {
      body.innerHTML = '<p class="sub">查询中…</p>';
      api('/yxyBalance', {}).then(function (d) {
        body.innerHTML = '';
        // 凭证有效但没有任何房间目标（账号未绑定 + 未手动选寝）→ 引导选寝
        if (d.needRoom) {
          body.appendChild(el('<p class="sub">' + esc(d.message || '请先选择寝室') + '</p>'));
          var ops = el('<div style="display:flex;gap:10px;margin-top:12px"></div>');
          var pickBtn = el('<button class="btn ghost" style="flex:1">选择寝室</button>');
          pickBtn.onclick = function () { renderRoomPicker(body); };
          ops.appendChild(pickBtn);
          var codeBtn = el('<button class="btn ghost" style="flex:1">输入寝室编码</button>');
          codeBtn.onclick = function () { renderCodeInput(body); };
          ops.appendChild(codeBtn);
          body.appendChild(ops);
          return;
        }
        body.appendChild(el(
          '<div style="display:flex;align-items:baseline;gap:8px;margin-bottom:6px">' +
            '<span style="font-size:32px;font-weight:700;color:var(--accent);line-height:1.1">' +
              esc(d.total) + '</span>' +
            '<span class="muted">元 · 电费余额</span>' +
          '</div>' +
          '<p class="sub">' + esc(d.roomName) + (d.manual ? ' <span class="badge">手动选寝</span>' : '') + '</p>'
        ));
        (d.items || []).forEach(function (i) {
          var unit = i.mdtype === '11202' ? ' 吨' : (i.mdtype === '10404' ? ' 度' : '');
          var statusLine = i.status && i.status !== '正常用电'
            ? '<div class="t2">' + esc(i.status) + '</div>' : '';
          body.appendChild(el(
            '<div class="row"><div class="main"><div class="t1">' + esc(i.name) + '</div>' + statusLine + '</div>' +
            '<div class="val" style="font-size:15px">' + esc(i.surplus) + unit +
            (i.amount ? '<span class="muted" style="font-size:11px"> / ¥' + esc(i.amount) + '</span>' : '') +
            '</div></div>'
          ));
        });

        // 操作行：切换寝室 / 手动输入编码 / 解除手动选寝
        var ops = el('<div style="display:flex;gap:10px;margin-top:12px"></div>');
        var pickBtn = el('<button class="btn ghost" style="flex:1">查其他寝室</button>');
        pickBtn.onclick = function () { renderRoomPicker(body); };
        ops.appendChild(pickBtn);
        var codeBtn = el('<button class="btn ghost" style="flex:1">输入编码</button>');
        codeBtn.onclick = function () { renderCodeInput(body); };
        ops.appendChild(codeBtn);
        if (d.manual) {
          var unBtn = el('<button class="btn ghost" style="flex:1">用回自己的房间</button>');
          unBtn.onclick = function () {
            api('/yxyClearRoom', {}).then(function () {
              toast('已切回绑定房间'); renderBalance(body);
            }).catch(function (e) { toast(e.message); });
          };
          ops.appendChild(unBtn);
        }
        body.appendChild(ops);
      }).catch(function (e) {
        body.innerHTML = '';
        var isAuth = e.kind === 'auth';
        body.appendChild(el('<p class="sub">' + esc(e.message) + '</p>'));
        var b = el('<button class="btn ghost" style="margin-top:10px">' +
          (isAuth ? '重新绑定凭证' : '重试') + '</button>');
        b.onclick = function () {
          if (isAuth) {
            native('/yxyLogin').then(function () { renderBalance(body); });
          } else { renderBalance(body); }
        };
        body.appendChild(b);
      });
    }

    /** 手动输入寝室编码：支持 5-03-12 / 50312 / 050312 等格式，前端推算四级编码 */
    function renderCodeInput(body) {
      body.innerHTML = '';
      var backBtn = el('<button class="btn ghost" style="margin-bottom:12px">← 返回</button>');
      backBtn.onclick = function () { renderBalance(body); };
      body.appendChild(backBtn);

      body.appendChild(el(
        '<p class="sub" style="margin-bottom:8px">输入寝室号，如 <b>3-04-018</b>（3号楼4层18室）。' +
        '也支持 <b>030418</b> 六位编码。</p>'
      ));

      var field = el(
        '<div class="field"><input id="roomCodeIn" type="text" placeholder="3-04-018 或 030418" ' +
        'autocomplete="off" style="width:100%;height:46px;border:0;border-radius:12px;' +
        'background:var(--field);padding:0 14px;font-size:16px;color:var(--text);outline:none;' +
        'border:1.5px solid transparent"></div>'
      );
      body.appendChild(field);

      var goBtn = el('<button class="btn">查询该寝室</button>');
      body.appendChild(goBtn);

      var result = el('<div style="margin-top:14px"></div>');
      body.appendChild(result);

      /** 解析输入 → {buildingCode, floorCode, roomCode}；失败返回 null */
      function parseRoomCode(text) {
        var t = (text || '').trim().replace(/（|）|\s/g, '');
        // 六位纯数字：楼栋2位+楼层2位+室号2位
        var m6 = t.match(/^(\d{2})(\d{2})(\d{2})$/);
        if (m6) return { buildingCode: m6[1], floorCode: m6[1] + m6[2], roomCode: m6[1] + m6[2] + m6[3] };
        // 3-04-018 / 3-4-18 / 30418（5位：楼1位+层2位+室2位）
        var mDash = t.match(/^(\d{1,2})-(\d{1,2})-(\d{1,3})$/);
        if (mDash) {
          var b = ('0' + mDash[1]).slice(-2);
          var f = ('0' + mDash[2]).slice(-2);
          var r = ('0' + mDash[3]).slice(-2);
          return { buildingCode: b, floorCode: b + f, roomCode: b + f + r };
        }
        var m5 = t.match(/^(\d)(\d{2})(\d{2})$/);
        if (m5) return { buildingCode: '0' + m5[1], floorCode: '0' + m5[1] + m5[2], roomCode: '0' + m5[1] + m5[2] + m5[3] };
        return null;
      }

      function showResult(d) {
        result.innerHTML = '';
        var box = el(
          '<div style="background:var(--accent-soft);border-radius:12px;padding:14px">' +
            '<div style="display:flex;align-items:baseline;gap:8px">' +
              '<span style="font-size:26px;font-weight:700;color:var(--accent)">' + esc(d.total) + '</span>' +
              '<span class="muted">元 · 电费余额</span>' +
            '</div>' +
            '<p class="sub" style="margin-top:4px">' + esc(d.roomName) + '</p>' +
          '</div>'
        );
        result.appendChild(box);
        (d.items || []).forEach(function (i) {
          var unit = i.mdtype === '11202' ? ' 吨' : (i.mdtype === '10404' ? ' 度' : '');
          result.appendChild(el(
            '<div class="row"><div class="main"><div class="t1">' + esc(i.name) + '</div></div>' +
            '<div class="val" style="font-size:14px">' + esc(i.surplus) + unit + '</div></div>'
          ));
        });
        var setBtn = el('<button class="btn" style="margin-top:10px">设为默认查询寝室</button>');
        setBtn.onclick = function () {
          api('/yxyPickRoom', {
            areaId: window.__yxyAreaId,
            buildingCode: d._buildingCode || '',
            floorCode: d._floorCode || '',
            roomCode: d._roomCode || ''
          }).then(function (r) {
            toast('已设为默认：' + r.roomName);
            renderBalance(body);
          }).catch(function (e) { toast(e.message || '设置失败'); });
        };
        result.appendChild(setBtn);
      }

      goBtn.onclick = function () {
        var parsed = parseRoomCode(field.querySelector('#roomCodeIn').value);
        if (!parsed) { toast('格式不对，试试 3-04-018 或 030418'); return; }
        goBtn.disabled = true; goBtn.textContent = '查询中…';
        result.innerHTML = '<p class="sub">查询中…</p>';

        api('/yxyRoomBalance', {
          areaId: window.__yxyAreaId || '',
          buildingCode: parsed.buildingCode,
          floorCode: parsed.floorCode,
          roomCode: parsed.roomCode
        }).then(function (d) {
          goBtn.disabled = false; goBtn.textContent = '查询该寝室';
          d._buildingCode = parsed.buildingCode;
          d._floorCode = parsed.floorCode;
          d._roomCode = parsed.roomCode;
          showResult(d);
        }).catch(function (e) {
          goBtn.disabled = false; goBtn.textContent = '查询该寝室';
          result.innerHTML = '<p class="sub">' + esc(e.message) + '</p>';
        });
      };
    }

    /** 四级联动选寝室：校区 → 楼栋 → 楼层 → 寝室 → 确认查询 */
    function renderRoomPicker(body) {
      body.innerHTML = '';
      var backToList = el('<button class="btn ghost" style="margin-bottom:12px">← 返回余额</button>');
      backToList.onclick = function () { renderBalance(body); };
      body.appendChild(backToList);

      body.appendChild(el('<p class="sub" style="margin-bottom:8px">选择要查询的寝室' +
        '<span class="muted">（用你自己的凭证查询，请尊重他人隐私）</span></p>'));

      var wrap = el('<div></div>');
      body.appendChild(wrap);

      function field(labelText, id) {
        return el('<div class="field"><label>' + labelText + '</label>' +
          '<select id="' + id + '" style="width:100%;height:46px;border:0;border-radius:12px;' +
          'background:var(--field);padding:0 10px;font-size:15px;color:var(--text);outline:none">' +
          '<option value="">加载中…</option></select></div>');
      }
      wrap.appendChild(field('校区', 'selArea'));
      wrap.appendChild(field('楼栋', 'selBuilding'));
      wrap.appendChild(field('楼层', 'selFloor'));
      wrap.appendChild(field('寝室', 'selRoom'));

      var goBtn = el('<button class="btn" style="margin-top:4px">查询该寝室</button>');
      goBtn.disabled = true;
      wrap.appendChild(goBtn);

      var result = el('<div id="pickResult" style="margin-top:14px"></div>');
      wrap.appendChild(result);

      function fill(sel, items, labelFn) {
        sel.innerHTML = '';
        (items || []).forEach(function (it) {
          var opt = document.createElement('option');
          opt.value = it.code || it.areaId;
          opt.textContent = labelFn(it);
          sel.appendChild(opt);
        });
      }
      function firstVal(sel) { return sel.value || null; }

      var selArea = wrap.querySelector('#selArea');
      var selBuilding = wrap.querySelector('#selBuilding');
      var selFloor = wrap.querySelector('#selFloor');
      var selRoom = wrap.querySelector('#selRoom');

      api('/yxyAreas', {}).then(function (d) {
        fill(selArea, d.items, function (a) { return a.name; });
        if ((d.items || []).length === 1) return loadBuildings(d.items[0].areaId);
      }).catch(function (e) { toast(e.message || '校区加载失败'); });

      function loadBuildings(areaId) {
        selBuilding.innerHTML = '<option value="">加载中…</option>';
        selFloor.innerHTML = '<option value="">先选楼栋</option>';
        selRoom.innerHTML = '<option value="">先选楼层</option>';
        api('/yxyBuildings', { areaId: areaId }).then(function (d) {
          fill(selBuilding, d.items, function (b) { return b.name || b.code; });
        }).catch(function (e) { toast(e.message || '楼栋加载失败'); });
      }
      selArea.onchange = function () { var v = firstVal(selArea); if (v) loadBuildings(v); };

      selBuilding.onchange = function () {
        var v = firstVal(selBuilding);
        selFloor.innerHTML = '<option value="">加载中…</option>';
        selRoom.innerHTML = '<option value="">先选楼层</option>';
        if (!v) return;
        api('/yxyFloors', { areaId: firstVal(selArea), buildingCode: v }).then(function (d) {
          fill(selFloor, d.items, function (f) { return (f.name || f.code); });
        }).catch(function (e) { toast(e.message || '楼层加载失败'); });
      };

      selFloor.onchange = function () {
        var v = firstVal(selFloor);
        selRoom.innerHTML = '<option value="">加载中…</option>';
        if (!v) return;
        api('/yxyRooms', {
          areaId: firstVal(selArea), buildingCode: firstVal(selBuilding), floorCode: v
        }).then(function (d) {
          fill(selRoom, d.items, function (r) { return r.name || r.code; });
          goBtn.disabled = false;
        }).catch(function (e) { toast(e.message || '寝室加载失败'); });
      };

      goBtn.onclick = function () {
        var roomCode = firstVal(selRoom);
        if (!roomCode) { toast('请先选到寝室'); return; }
        goBtn.disabled = true; goBtn.textContent = '查询中…';
        result.innerHTML = '<p class="sub">查询中…</p>';
        api('/yxyRoomBalance', {
          areaId: firstVal(selArea),
          buildingCode: firstVal(selBuilding),
          floorCode: firstVal(selFloor),
          roomCode: roomCode
        }).then(function (d) {
          goBtn.disabled = false; goBtn.textContent = '查询该寝室';
          result.innerHTML = '';
          var box = el(
            '<div style="background:var(--accent-soft,#eef4ff);border-radius:12px;padding:14px">' +
              '<div style="display:flex;align-items:baseline;gap:8px">' +
                '<span style="font-size:26px;font-weight:700;color:var(--accent)">' + esc(d.total) + '</span>' +
                '<span class="muted">元 · 电费余额</span>' +
              '</div>' +
              '<p class="sub" style="margin-top:4px">' + esc(d.roomName) + '</p>' +
            '</div>'
          );
          result.appendChild(box);
          (d.items || []).forEach(function (i) {
            var unit = i.mdtype === '11202' ? ' 吨' : (i.mdtype === '10404' ? ' 度' : '');
            result.appendChild(el(
              '<div class="row"><div class="main"><div class="t1">' + esc(i.name) + '</div></div>' +
              '<div class="val" style="font-size:14px">' + esc(i.surplus) + unit + '</div></div>'
            ));
          });
          var setBtn = el('<button class="btn" style="margin-top:10px">设为默认查询寝室</button>');
          setBtn.onclick = function () {
            api('/yxyPickRoom', {
              areaId: firstVal(selArea),
              buildingCode: firstVal(selBuilding),
              floorCode: firstVal(selFloor),
              roomCode: firstVal(selRoom)
            }).then(function (r) {
              toast('已设为默认：' + r.roomName);
              renderBalance(body);
            }).catch(function (e) { toast(e.message || '设置失败'); });
          };
          result.appendChild(setBtn);
        }).catch(function (e) {
          goBtn.disabled = false; goBtn.textContent = '查询该寝室';
          result.innerHTML = '<p class="sub">' + esc(e.message) + '</p>';
        });
      };
    }

    api('/yxyStatus').then(function (st) {
      elecCard(st.bound, st.at);
      // 预取校区 areaId 供「手动输入编码」模式使用（湖州学院只有一个校区）
      api('/yxyAreas', {}).then(function (d) {
        if (d.items && d.items.length) window.__yxyAreaId = d.items[0].areaId;
      }).catch(function () { });
    }).catch(function () {
      body.innerHTML = '<p class="sub">状态读取失败</p>';
    });
  }

  // ---------------- 作业（学习通 + 手动） ----------------

  /** Serialize writes so quick edits cannot be overwritten by an older request. */
  function pushWidgetData() {
    var snapshot = loadCustom(), revision = customRevision;
    customSaveQueue = customSaveQueue.then(function () {
      return api('/updateWidgetData', { customSlots: snapshot }).then(function () {
        if (revision === customRevision) localStorage.removeItem('custom_courses_dirty');
      });
    }).catch(function (e) { toast(e.message || '自定义课程尚未同步到提醒，请重试'); });
    return customSaveQueue;
  }

  var CUSTOM_WORK_KEY = 'custom_works_v1';
  function loadCustomWorks() {
    try { return JSON.parse(localStorage.getItem(CUSTOM_WORK_KEY) || '[]'); }
    catch (e) { return []; }
  }
  /** 保存到 localStorage 并镜像到原生 SharedPreferences（localStorage 意外清空后可恢复） */
  function saveCustomWorks(list) {
    localStorage.setItem(CUSTOM_WORK_KEY, JSON.stringify(list));
    api('/customWorks', { items: list }).catch(function () { });
  }
  /** 作业稳定标识：优先 id，旧数据按内容生成（删除时按此匹配，避免下标错位） */
  function workKey(w) {
    return 'k-' + String(w.title || '') + '|' + String(w.due || 0) + '|' + String(w.note || '');
  }

  /** 启动恢复：localStorage 有数据就不动；为空且原生有备份时才恢复（防止旧数据覆盖新编辑） */
  function restoreCustomWorks() {
    var local = loadCustomWorks();
    if (local.length) { api('/customWorks', { items: local }).catch(function () { }); return; }
    api('/customWorks', {}).then(function (d) {
      var items = d && d.items || [];
      if (items.length) {
        localStorage.setItem(CUSTOM_WORK_KEY, JSON.stringify(items));
        // 页面已画出作业区块的话，重绘一次让恢复的数据立刻可见
        var sec = document.getElementById('mwSection');
        if (sec) {
          var cnt = sec.querySelector('.badge');
          if (cnt) cnt.textContent = items.length + ' 项';
          if (typeof document.dispatchEvent === 'function' && typeof CustomEvent === 'function') {
          document.dispatchEvent(new CustomEvent('customworks-restored'));
        }
        }
      }
    }).catch(function () { });
  }
  // 作业区块监听恢复事件（mock DOM 无 addEventListener 时跳过）
  if (typeof document.addEventListener === 'function') {
    document.addEventListener('customworks-restored', function () {
      if (typeof studyTab !== 'undefined' && studyTab === 'cx' && state.tab === 'study') drawStudy();
    });
  }

  /**
   * 自由文本 → 时间戳。支持：
   *  2025-12-30 15:00 / 12-30 15:00 / 12/30 / 12月30日15点 / 30日 20:00
   *  今天/明天/后天/大后天 [+ 早上/上午/中午/下午/晚上] [+ 3点/3点半/15:00/3点05]
   *  周一~周日 [+ 同上时间词]
   * 认不出返回 null（调用方提示换写法）。
   */
  function parseDueText(str) {
    if (!str) return null;
    str = str.trim().replace(/：/g, ':');
    var now = new Date();
    var Y = now.getFullYear(), Mo = now.getMonth(), D = now.getDate();
    var base = null;          // 日期部分
    var hh = null, mm = 0;    // 时间部分
    var m;

    // 相对词：今天/明天/后天/大后天
    m = str.match(/大后天|后天|明天|今天/);
    if (m) {
      var off = { '今天': 0, '明天': 1, '后天': 2, '大后天': 3 }[m[0]];
      var d0 = new Date(Y, Mo, D + off);
      base = [d0.getFullYear(), d0.getMonth() + 1, d0.getDate()];
      str = str.replace(m[0], ' ');
    }
    // 星期：周X / 星期X / 礼拜X（本周未过→本周，已过→下周）
    m = str.match(/(?:周|星期|礼拜)\s*([一二三四五六日天末])/);
    if (m && !base) {
      var wmap = { '一': 1, '二': 2, '三': 3, '四': 4, '五': 5, '六': 6, '日': 0, '天': 0, '末': 6 };
      var target = wmap[m[1]];
      var cur = now.getDay();
      var diff = (target - cur + 7) % 7;
      if (diff === 0) diff = 7;
      var d1 = new Date(Y, Mo, D + diff);
      base = [d1.getFullYear(), d1.getMonth() + 1, d1.getDate()];
      str = str.replace(m[0], ' ');
    }

    // 时间词：下午/晚上 → +12；中午/上午不加（中午12点半=12:30）
    var hasPm = /下午|晚上|傍晚|今晚/.test(str);
    var hasNoon = /中午/.test(str);
    m = str.match(/(\d{1,2})\s*[:：点时]\s*(半|\d{1,2})?/);
    if (m) {
      hh = +m[1];
      if (m[2] === '半') mm = 30;
      else if (m[2]) mm = +m[2];
      if (hh <= 11 && hasPm) hh += 12;   // 下午3点→15点；中午12点保持12
      if (hh > 23) hh = 23;
      str = str.replace(m[0], ' ');
    } else if (hasPm) {
      // "晚上"没给钟点 → 默认 20:00
      hh = 20; mm = 0;
    } else if (hasNoon) {
      hh = 12; mm = 0;   // "中午"没给钟点 → 12:00
    }

    // 绝对日期：2025-12-30 / 12-30 / 12/30 / 12月30日 / 30日
    if (!base) {
      m = str.match(/(\d{4})[-/年.](\d{1,2})[-/月.](\d{1,2})/);
      if (m) base = [+m[1], +m[2], +m[3]];
    }
    if (!base) {
      m = str.match(/(\d{1,2})[-/月.](\d{1,2})/);
      if (m) {
        var mo2 = +m[1], da2 = +m[2];
        if (mo2 >= 1 && mo2 <= 12 && da2 >= 1 && da2 <= 31) {
          var cand = new Date(Y, mo2 - 1, da2);
          if (cand.getTime() < now.getTime() - 180 * 86400000) cand = new Date(Y + 1, mo2 - 1, da2);  // 已过半年→明年
          base = [cand.getFullYear(), mo2, da2];
        }
      }
    }
    if (!base) {
      m = str.match(/(\d{1,2})\s*日/);
      if (m) {
        var da3 = +m[1];
        if (da3 >= 1 && da3 <= 31) {
          var cand2 = new Date(Y, Mo, da3);
          if (cand2.getTime() < now.getTime()) cand2 = new Date(Y, Mo + 1, da3);  // 本月已过→下月
          base = [cand2.getFullYear(), cand2.getMonth() + 1, da3];
        }
      }
    }
    // 只有钟点没有日期："15:00" → 今天还没到算今天，过了算明天
    if (!base && hh != null) {
      var cand3 = new Date(Y, Mo, D);
      if (cand3.getTime() + hh * 3600000 + mm * 60000 <= now.getTime()) cand3 = new Date(Y, Mo, D + 1);
      base = [cand3.getFullYear(), cand3.getMonth() + 1, cand3.getDate()];
    }

    if (!base) return null;
    var out = new Date(base[0], base[1] - 1, base[2], hh == null ? 23 : hh, mm, 0);
    if (isNaN(out.getTime())) return null;
    return out.getTime();
  }

  /** 截止倒计时："3天2小时后截止" / "5小时后截止" / "已过期" */
  function dueWord(ts) {
    if (!ts) return '';
    var diff = ts - Date.now();
    if (diff <= 0) return '已过期';
    var d = Math.floor(diff / 86400000);
    var h = Math.floor((diff % 86400000) / 3600000);
    var m = Math.floor((diff % 3600000) / 60000);
    if (d > 0) return d + '天' + h + '小时后截止';
    if (h > 0) return h + '小时' + m + '分后截止';
    return m + '分钟后截止';
  }

  function drawCx(root) {
    // 用户要求：顶部 tab 已标"作业"，卡片内**不要**再有一个"作业"标题；
    // 卡片内直接两个板块：我的作业（上）、学习通作业（下）。
    var card = el('<div class="card"><div id="cxBody"></div></div>');
    root.appendChild(card);
    var body = card.querySelector('#cxBody');

    api('/cxStatus').then(function (st) {
      if (!st.bound) {
        body.innerHTML = '';
        body.appendChild(el(
          '<p class="sub" style="margin-bottom:14px">学习通未绑定</p>'
        ));
        var b = el('<button class="btn">绑定学习通</button>');
        b.onclick = function () { switchTab('me'); drawAccounts(); };
        body.appendChild(b);
        drawManualWorks(body, true);
        return;
      }
      loadCxWorks(body);
    }).catch(function (e) {
      if (!body.isConnected) return;
      body.innerHTML = '<p class="sub">' + esc(e.message || '账号状态读取失败') + '</p><button class="mini-btn">重试</button>';
      body.querySelector('button').onclick = drawStudy;
      drawManualWorks(body, true);
    });
  }

  function loadCxWorks(body) {
    var cxSec = el('<div id="cxSec"></div>');
    drawManualWorks(body, false);
    body.appendChild(cxSec);
    var last = null;

    function load(force) {
      var button = cxSec.querySelector('#cxRefresh');
      if (button) { button.disabled = true; button.textContent = '同步中…'; }
      else cxSec.textContent = '正在读取学习通作业…';
      api('/cxWorks', { refresh: force }).then(function (d) {
        last = d;
        render(d, '');
      }).catch(function (e) {
        if (e.kind === 'auth') last = null;
        render(last, e.message || '读取失败');
      });
    }
    function render(d, error) {
      cxSec.innerHTML = '';
      var items = d ? d.items : [];
      var complete = d && Number.isInteger(d.readCourses) && d.readCourses === d.courseCount;
      var message = '';
      if (error) message = '同步失败 · ' + error + (last ? '（上次结果）' : '');
      else if (!complete) {
        message = (d.readCourses ? '部分课程未同步' : '作业未同步') +
          '（已读取 ' + d.readCourses + '/' + d.courseCount + ' 门）';
        if (d.reason) message += ' · ' + d.reason;
      }
      cxSec.appendChild(el(
        '<div style="display:flex;align-items:center;gap:8px;margin-bottom:6px">' +
          '<div style="flex:1;font-weight:700;font-size:14px;color:var(--sub)">学习通作业</div>' +
          '<button class="mini-btn" id="cxRefresh">' + (message ? '重试' : '刷新') + '</button></div>'));
      cxSec.querySelector('#cxRefresh').onclick = function () { load(true); };
      if (message) cxSec.appendChild(el('<p class="sub" role="status">' + esc(message) + '</p>'));
      // 航院通同款状态分档：否定词先判（「未完成」含「完成」）
      function bucketOf(st) {
        st = String(st || '').trim();
        if (!st) return 'other';
        var todoE = ['未交', '未开始', '待互评'];
        var doneE = ['已完成', '待批阅', '已批阅', '已互评'];
        var todoW = ['未交', '未完成', '未提交', '未开始', '待提交', '待完成', '进行中', '未批阅'];
        var doneW = ['已完成', '已提交', '已交', '已批阅', '待批阅', '已通过', '已互评', '已作答', '已参加'];
        for (var i = 0; i < todoE.length; i++) if (todoE[i] === st) return 'todo';
        for (var i2 = 0; i2 < doneE.length; i2++) if (doneE[i2] === st) return 'done';
        for (var i3 = 0; i3 < todoW.length; i3++) if (st.indexOf(todoW[i3]) >= 0) return 'todo';
        for (var i4 = 0; i4 < doneW.length; i4++) if (st.indexOf(doneW[i4]) >= 0) return 'done';
        return 'other';
      }

      // 解析截止时间（cxParseDue 简化版）："结束时间：10-20 15:00" / "2026-10-20 15:00"
      function parseDue(text) {
        if (!text) return null;
        var str = String(text);
        if (str.indexOf('开始') >= 0 && str.indexOf('结束') < 0 && str.indexOf('截止') < 0) return null;
        var kws = ['结束时间', '截止时间', '结束', '截止'];
        for (var k = 0; k < kws.length; k++) {
          var ki = str.indexOf(kws[k]);
          if (ki >= 0) { str = str.slice(ki); break; }
        }
        var now = Date.now();
        var m = /(\d{4})-(\d{1,2})-(\d{1,2})[\sT]+(\d{1,2}):(\d{2})/.exec(str);
        if (m) return new Date(+m[1], +m[2]-1, +m[3], +m[4], +m[5], 0).getTime();
        m = /(\d{1,2})-(\d{1,2})\s+(\d{1,2}):(\d{2})/.exec(str);
        if (!m) return null;
        var yr = new Date().getFullYear();
        var t = new Date(yr, +m[1]-1, +m[2], +m[3], +m[4], 0).getTime();
        if (t > now + 180*86400000 || t < now - 180*86400000) {
          t = new Date(yr + (t < now - 180*86400000 ? 1 : -1), +m[1]-1, +m[2], +m[3], +m[4], 0).getTime();
        }
        return t;
      }

      function dueWord(ts) {
        if (!ts) return '';
        var diff = ts - Date.now();
        if (diff <= 0) return '已截止';
        var d = Math.floor(diff / 86400000);
        var h = Math.floor((diff % 86400000) / 3600000);
        var m2 = Math.floor((diff % 3600000) / 60000);
        if (d > 0) return d + '天' + h + '小时后截止';
        if (h > 0) return h + '小时' + m2 + '分后截止';
        return m2 + '分钟后截止';
      }

      // 分类：未完成在前，待批阅其后，已完成/其他不显示
      var todo = [], reviewing = [];
      items.forEach(function (w) {
        w._bucket = bucketOf(w.status);
        w._due = parseDue(w.raw || w.status);
        if (w._bucket === 'todo') todo.push(w);
        else if (w.status === '待批阅') reviewing.push(w);
        else if (w._bucket === 'other') todo.push(w);
        // done / other：不显示（用户要求"已经完成的作业就不再显示"）
      });
      // 排序：都有截止时间的按时间升序；没有的排最后
      function sortByDue(arr) {
        arr.sort(function (a, b) {
          if (a._due && b._due) return a._due - b._due;
          if (a._due) return -1;
          if (b._due) return 1;
          return 0;
        });
      }
      sortByDue(todo); sortByDue(reviewing);

      function workRow(w) {
        var dw = dueWord(w._due);
        var overdue = w._due && w._due < Date.now();
        return el(
          '<div class="row">' +
            '<div class="main"><div class="t1">' + esc(w.title) + '</div>' +
              '<div class="t2">' + esc(w.course) + (w.stale ? ' · 上次结果' : '') +
                (w.raw ? ' · ' + esc(String(w.raw).replace(/\s+/g, ' ').slice(0, 30)) : '') + '</div></div>' +
            (dw ? '<div class="' + (overdue ? 'muted' : 'val') + '" style="font-size:12px;font-weight:' +
              (overdue ? '400' : '600') + ';color:' + (overdue ? 'var(--faint)' : 'var(--accent)') + '">' +
              esc(dw) + '</div>' :
             '<span class="badge dim">' + esc(w.status || '状态待确认') + '</span>') +
          '</div>'
        );
      }

      if (todo.length) {
        todo.forEach(function (w) { cxSec.appendChild(workRow(w)); });
      }
      if (reviewing.length) {
        cxSec.appendChild(el('<p class="muted" style="margin:10px 0 0">待批阅 ' + reviewing.length + ' 项</p>'));
        reviewing.forEach(function (w) {
          var r = workRow(w);
          cxSec.appendChild(r);
        });
      }
      if (complete && !error && !todo.length && !reviewing.length) {
        cxSec.appendChild(el('<p class="sub">没有待办的作业。</p>'));
      }
    }
    load(false);
  }

  /** 手动作业：自己加的内容+截止时间，显示倒计时 */
  function drawManualWorks(body, compact) {
    // 幂等：旧的同名区块先移除，杜绝重复
    var old1 = document.getElementById('mwSection');
    if (old1) old1.remove();
    var list = loadCustomWorks();
    var sec = el(
      '<div id="mwSection" style="margin-top:14px;padding-top:10px;border-top:.5px solid var(--rule)">' +
        '<div style="display:flex;align-items:center;gap:8px;margin-bottom:4px">' +
          '<div style="flex:1;font-weight:700;font-size:14px;color:var(--sub)">手动作业</div>' +
          '<span class="badge dim">' + list.length + ' 项</span>' +
          '<button class="mini-btn" id="mwAdd">+ 添加</button>' +
        '</div>' +
        '<div id="mwList"></div>' +
      '</div>'
    );
    body.appendChild(sec);
    var listEl = sec.querySelector('#mwList');

    function render() {
      listEl.innerHTML = '';
      var stored = loadCustomWorks();
      if (!stored.length) {
        listEl.appendChild(el('<p class="muted">还没有手动添加的作业</p>'));
        return;
      }
      // 🔴 排序必须用副本：以前直接 sort 原数组，导致 data-i 是排序后下标，
      //    而删除时重新读原始顺序 splice 同一下标 → 删错条目，作业"莫名其妙消失"。
      var view = stored.slice().sort(function (a, b) { return (a.due || 0) - (b.due || 0); });
      view.forEach(function (w) {
        var dw = dueWord(w.due);
        var overdue = w.due && w.due < Date.now();
        var row = el(
          '<div class="row">' +
            '<div class="main"><div class="t1">' + esc(w.title) + '</div>' +
              '<div class="t2">' + esc(w.note || '') + '</div></div>' +
            '<div style="text-align:right">' +
              '<div class="' + (overdue ? 'muted' : 't2') + '" style="' +
                (overdue ? '' : 'color:var(--accent);font-weight:600') + '">' + esc(dw) + '</div>' +
              '<button class="mini-btn danger" data-i="' + esc(String(w.id || workKey(w))) + '">删</button>' +
            '</div>' +
          '</div>'
        );
        row.querySelector('[data-i]').onclick = function () {
          var key = this.dataset.i;
          var cur2 = loadCustomWorks();
          var idx = -1;
          for (var k = 0; k < cur2.length; k++) {
            if (String(cur2[k].id || workKey(cur2[k])) === key) { idx = k; break; }
          }
          if (idx < 0) { render(); return; }   // 已被别处删除，重绘即可
          cur2.splice(idx, 1);
          saveCustomWorks(cur2);
          render();
        };
        listEl.appendChild(row);
      });
    }

    sec.querySelector('#mwAdd').onclick = function () {
      var mask = el(
        '<div style="position:fixed;inset:0;background:var(--scrim);z-index:220;display:flex;align-items:flex-end">' +
          '<div style="background:var(--card);width:100%;border-radius:20px 20px 0 0;padding:20px 18px calc(20px + env(safe-area-inset-bottom));max-height:86vh;overflow-y:auto">' +
            '<h2 style="margin:0 0 14px;font-size:18px">添加作业</h2>' +
            '<div class="field"><label>作业内容</label><input id="mwTitle" placeholder="如：交读书报告"></div>' +
            '<div class="field"><label>备注（可选）</label><input id="mwNote" placeholder="补充说明"></div>' +
            '<div class="field"><label>截止时间（可手输，如 明天下午3点 / 12-30 15:00 / 12月30日 / 周五 20:00；留空=不提醒）</label><input id="mwDue" placeholder="自由填写，自动识别"></div>' +
            '<button class="btn" id="mwSave">添加</button>' +
            '<button class="btn ghost" id="mwCancel" style="margin-top:10px">取消</button>' +
          '</div></div>'
      );
      document.body.appendChild(mask);
      mask.querySelector('#mwCancel').onclick = function () { mask.remove(); };
      mask.onclick = function (e) { if (e.target === mask) mask.remove(); };
      mask.querySelector('#mwSave').onclick = function () {
        var title = mask.querySelector('#mwTitle').value.trim();
        if (!title) { toast('内容要填'); return; }
        var dueV = mask.querySelector('#mwDue').value.trim();
        var due = parseDueText(dueV);
        if (dueV && due === null) { toast('没认出这个时间，换种写法试试'); return; }
        var cur = loadCustomWorks();
        cur.push({
          id: 'w-' + Date.now() + '-' + Math.random().toString(36).slice(2),
          title: title,
          note: mask.querySelector('#mwNote').value.trim(),
          due: due || 0
        });
        saveCustomWorks(cur);
        mask.remove();
        toast(due ? '已添加，' + new Date(due).toLocaleString('zh-CN', {month:'numeric', day:'numeric', hour:'2-digit', minute:'2-digit'}) + ' 提醒'
                 : '已添加（不限时）');
        render();
      };
    };

    if (compact && !list.length) {
      sec.querySelector('#mwAdd').style.display = 'inline-block';
    }
    render();
  }

  // ---------------- 成绩 ----------------

  function drawGrades() {
    var p = page(); p.innerHTML = '';
    p.appendChild(el('<div class="head"><h1>成绩</h1></div>'));

    if (!state.grades) {
      p.appendChild(el('<div class="card"><p class="sub">加载中…</p></div>'));
      loadGrades(); return;
    }

    var g = state.grades;
    p.appendChild(el(
      '<div class="card">' +
        '<div style="display:flex;gap:16px">' +
          '<div style="flex:1"><div class="muted">加权绩点 GPA</div>' +
            '<div style="font-size:34px;font-weight:700;color:var(--accent);line-height:1.1">' + esc(g.gpa) + '</div></div>' +
        '</div>' +
      '</div>'
    ));

    // 按学期分组
    var groups = {};
    (g.items || []).forEach(function (i) {
      var k = i.year + ' 第' + i.term + '学期';
      (groups[k] = groups[k] || []).push(i);
    });

    Object.keys(groups).sort().reverse().forEach(function (k) {
      var list = groups[k];
      var card = el('<div class="card"><h2>' + esc(k) + ' · ' + list.length + ' 门</h2></div>');
      list.forEach(function (i) {
        var scoreColor = parseFloat(i.score) >= 60 ? 'var(--accent)' : 'var(--danger)';
        card.appendChild(el(
          '<div class="row">' +
            '<div class="main"><div class="t1">' + esc(i.courseName) + '</div>' +
              '<div class="t2">' + esc(i.credit) + ' 学分 · 绩点 ' + esc(i.gpa) + (i.teacher ? ' · ' + esc(i.teacher) : '') + '</div></div>' +
            '<div class="val" style="color:' + scoreColor + '">' + esc(i.score) + '</div>' +
          '</div>'
        ));
      });
      p.appendChild(card);
    });
  }

  // ---------------- 我的 ----------------

  function drawMe() {
    var p = page(); p.innerHTML = '';
    p.appendChild(el('<div class="head"><h1>我的</h1></div>'));

    if (!state.status || !state.status.bound) {
      var card = el(
        '<div class="card">' +
          '<h2>绑定教务系统</h2>' +
          '<p class="sub" style="margin-bottom:16px">学校统一身份认证</p>' +
          '<div class="field"><label>学号</label><input id="inXh" type="text" inputmode="numeric" placeholder="2025xxxxxx" autocomplete="off"></div>' +
          '<div class="field"><label>密码</label><input id="inPwd" type="password" placeholder="统一身份认证密码" autocomplete="off"></div>' +
          '<button class="btn" id="btnBind">登录并同步</button>' +
          '<div class="hintbox" style="margin-top:10px">' +
            '校外请先连接 aTrust 隧道。' +
          '</div>' +
        '</div>'
      );
      p.appendChild(card);
      document.getElementById('btnBind').onclick = doBind;


      return;
    }

    var st = state.status;
    p.appendChild(el(
      '<div class="card">' +
        '<div class="row" style="border:0;padding-top:0">' +
          '<div style="width:48px;height:48px;border-radius:50%;background:var(--accent);color:var(--on-accent);display:grid;place-items:center;font-weight:700;font-size:19px">' +
            esc((st.name || '?').slice(0, 1)) +
          '</div>' +
          '<div class="main">' +
            '<div class="t1" style="font-size:16px">' + esc(st.name || '已绑定') + '</div>' +
            '<div class="t2">' + esc(st.xh || '') + (st.className ? ' · ' + esc(st.className) : '') + '</div>' +
          '</div>' +
        '</div>' +
        '<button class="btn" id="btnSync" style="margin-top:6px">一键同步教务数据</button>' +
        '<p class="muted" style="margin:8px 0 0;text-align:center" id="syncHint"></p>' +
      '</div>'
    ));

    // 账号管理（二级页：教务 + 学习通 + 解绑）
    p.appendChild(el(
      '<div class="card">' +
        '<div class="row linkrow" id="goAccounts">' +
          '<div class="main"><div class="t1">账号管理</div>' +
            '<div class="t2">教务 · 学习通 · 解除绑定</div></div>' +
          '<div class="chev">›</div>' +
        '</div>' +
        '<div class="row linkrow" id="goAddCourse">' +
          '<div class="main"><div class="t1">添加课程</div>' +
            '<div class="t2" id="addCourseSub">自定义课程管理</div></div>' +
          '<div class="chev">›</div>' +
        '</div>' +
        '<div class="row linkrow" id="goTermSet">' +
          '<div class="main"><div class="t1">学期设置</div>' +
            '<div class="t2">开学时间 · 共 ' + (st.termWeeks || 18) + ' 周</div></div>' +
          '<div class="chev">›</div>' +
        '</div>' +
        '<div class="row linkrow" id="goMsgSettings">' +
          '<div class="main"><div class="t1">消息设置</div>' +
            '<div class="t2">自动同步间隔 · 上课提醒时间</div></div>' +
          '<div class="chev">›</div>' +
        '</div>' +
        '<div class="row linkrow" id="goPinWidget">' +
          '<div class="main"><div class="t1">桌面小部件</div>' +
            '<div class="t2">添加桌面信息卡</div></div>' +
          '<div class="chev">›</div>' +
        '</div>' +
        '<div class="row linkrow" id="goClearCache">' +
          '<div class="main"><div class="t1">清理缓存</div>' +
            '<div class="t2" id="cacheSize2">计算中…</div></div>' +
          '<div class="chev">›</div>' +
        '</div>' +
        '<div class="row linkrow" id="goCheckUpdate">' +
          '<div class="main"><div class="t1">检查更新</div>' +
            '<div class="t2" id="updHint">点击检查新版本</div></div>' +
          '<div class="chev">›</div>' +
        '</div>' +
      '</div>'
    ));
    document.getElementById('goAccounts').onclick = function () { drawAccounts(); };
    document.getElementById('goAddCourse').onclick = function () { drawCourseManager(); };
    document.getElementById('goTermSet').onclick = function () { drawTermSettings(); };
    document.getElementById('goMsgSettings').onclick = function () { drawMsgSettings(); };
    document.getElementById('goPinWidget').onclick = function () {
      // 一键钉桌面：系统弹"添加小组件"确认框（Android 8+ 官方 API）
      native('/pinWidget').then(function () {
        toast('请选择要添加的桌面卡片');
      }).catch(function (e) { toast(e.message || '打开失败'); });
    };
    document.getElementById('goClearCache').onclick = function () {
      var t = document.getElementById('cacheSize2');
      if (t) t.textContent = '清理中…';
      native('/clearCache').then(function (d) {
        toast('已清理 ' + fmtBytes(d.freed));
        if (t) t.textContent = fmtBytes(0) + '（刚清理）';
      }).catch(function (e) {
        toast(e.message || '清理失败');
        if (t) t.textContent = '未知';
      });
    };
    document.getElementById('goCheckUpdate').onclick = function () {
      var hint = document.getElementById('updHint');
      if (hint) hint.textContent = '检查中…';
      checkUpdate().then(function (d) {
        if (d && d.upToDate) {
          if (hint) hint.textContent = '已是最新版本';
          return;
        }
        showUpdateDialog(d, true);
        if (hint) hint.textContent = '发现新版本 v' + d.version;
      }).catch(function (e) {
        if (hint) hint.textContent = '检查失败，稍后再试';
        toast(e.message || '检查失败');
      });
    };
    native('/cacheInfo').then(function (d) {
      var t = document.getElementById('cacheSize2');
      if (t) t.textContent = fmtBytes(d.bytes);
    }).catch(function () { });

    // 一键同步
    document.getElementById('btnSync').onclick = function () {
      var b = document.getElementById('btnSync');
      b.disabled = true; b.textContent = '正在同步（课表/成绩/考试）…';
      api('/sync').then(function () {
        toast('同步完成');
        state.tt = null; state.grades = null; state.exams = null;
        loadStatus().then(function () { drawMe(); });
        // 立即刷新课表缓存并重画（用户常停在本页，回来时已是新数据）
        loadTimetable();
      }).catch(function (e) {
        toast(e.message || '同步失败，请检查网络');
        b.disabled = false; b.textContent = '一键同步教务数据';
      });
    };

    function fmtAt(ms) {
      if (!ms) return '从未';
      var d = new Date(ms);
      return (d.getMonth() + 1) + '月' + d.getDate() + '日 ' +
        String(d.getHours()).padStart(2, '0') + ':' + String(d.getMinutes()).padStart(2, '0');
    }
    var hintEl = document.getElementById('syncHint');
    if (hintEl) {
      hintEl.textContent = '课表 ' + fmtAt(st.ttAt) + ' · 成绩 ' + fmtAt(st.gradesAt) +
        ' · 考试 ' + fmtAt(st.examsAt);
    }
    document.getElementById('btnSync').onclick = function () {
      var b = document.getElementById('btnSync');
      b.disabled = true; b.textContent = '正在同步（课表/成绩/考试）…';
      api('/sync').then(function () {
        toast('同步完成');
        state.tt = null; state.grades = null; state.exams = null;
        loadStatus().then(function () { drawMe(); });
        // 立即刷新课表缓存并重画（用户常停在本页，回来时已是新数据）
        loadTimetable();
      }).catch(function (e) {
        toast(e.message || '同步失败，请检查网络');
        b.disabled = false; b.textContent = '一键同步教务数据';
      });
    };

  }

  /**
   * 更新弹窗：notes 列表 + 下载进度 + 以后再说（只跳过当前版本）。
   * 航院通同款交互：下载在自己页面内显示进度，完成后拉起安装器；
   * 校验失败给浏览器兜底链接。
   */
  /**
   * 检查更新统一入口。
   * 返回：{version,code,notes...}=有新版 | {upToDate:true}=已是最新 | reject=真失败
   */
  function checkUpdate() {
    return api('/updCheck', {}).then(function (d) {
      if (d && d.upToDate) return d;
      if (d && d.jsFallback) return fetchManifestFallback();
      return d;
    }).catch(function () {
      return fetchManifestFallback();
    });
  }

  var MANIFEST_URLS = [
    'https://cnb.cool/qingfeng723/huyuantong/-/git/raw/master/version.json',
    'https://cnb.cool/qingfeng723/huyuantong/-/git/raw/main/version.json'
  ];
  function fetchManifestFallback() {
    var tryOne = function (i) {
      if (i >= MANIFEST_URLS.length) return Promise.reject(new Error('网络不通，取不到更新清单'));
      return fetch(MANIFEST_URLS[i], { cache: 'no-store' }).then(function (r) {
        if (!r.ok) throw new Error('HTTP ' + r.status);
        return r.text();
      }).then(function (text) {
        return api('/updCheckRemote', { text: text });
      }).catch(function () { return tryOne(i + 1); });
    };
    return tryOne(0);
  }

  function showUpdateDialog(d, manual) {
    // 「以后再说」跳过的版本：手动检查时仍显示，每天自动检查时不再打扰
    var skipped = localStorage.getItem('updSkip');
    if (skipped === d.version && !manual) return;

    var old = document.getElementById('updDialog');
    if (old) old.remove();
    var mask = el(
      '<div id="updDialog" style="position:fixed;inset:0;background:var(--scrim);z-index:999;' +
        'display:flex;align-items:flex-end;justify-content:center">' +
        '<div style="background:var(--card);border-radius:18px 18px 0 0;padding:20px 20px 26px;width:100%;max-width:480px">' +
          '<div style="font-size:18px;font-weight:700;margin-bottom:4px">发现新版本 v' + esc(d.version) + '</div>' +
          '<div class="muted" style="margin-bottom:12px">更新内容：</div>' +
          '<div style="max-height:180px;overflow-y:auto">' +
            (d.notes || []).map(function (n) {
              return '<div style="font-size:14px;line-height:1.8;color:var(--text)">· ' + esc(n) + '</div>';
            }).join('') +
          '</div>' +
          '<div id="updProg" class="muted" style="margin-top:12px;font-size:13px;min-height:18px"></div>' +
          '<div style="display:flex;gap:10px;margin-top:12px">' +
            '<button class="btn ghost" id="updLater" style="flex:1">以后再说</button>' +
            '<button class="btn" id="updGo" style="flex:2">立即更新</button>' +
          '</div>' +
        '</div>' +
      '</div>'
    );
    document.body.appendChild(mask);
    mask.querySelector('#updLater').onclick = function () {
      localStorage.setItem('updSkip', d.version);
      mask.remove();
    };
    mask.querySelector('#updGo').onclick = function () {
      var go = this;
      var prog = mask.querySelector('#updProg');
      go.disabled = true; go.textContent = '准备下载…';
      api('/updDownload', {}).then(function (r) {
        var id = r.id;
        var timer = setInterval(function () {
          api('/updProgress', { id: id }).then(function (p) {
            if (p.progress === 100) {
              clearInterval(timer);
              prog.textContent = '校验安装包…';
              api('/updInstall', {}).then(function (ri) {
                mask.remove();
                if (ri.ok) {
                  toast('正在打开安装程序');
                } else {
                  // 校验失败/拉起失败：浏览器兜底
                  if (ri.fallback) {
                    window.Native && window.Native.openBrowser
                      ? window.Native.openBrowser(ri.fallback)
                      : location.href = ri.fallback;
                  }
                  toast('安装校验未通过，已改用浏览器下载');
                }
              }).catch(function () {
                mask.remove(); toast('安装失败，请稍后重试');
              });
            } else if (p.progress === -2) {
              clearInterval(timer);
              go.disabled = false; go.textContent = '重新下载';
              prog.textContent = '下载失败，请检查网络后重试';
            } else if (p.progress >= 0) {
              prog.textContent = '下载中 ' + p.progress + '%';
              go.textContent = p.progress + '%';
            } else {
              prog.textContent = '下载中…';
            }
          }).catch(function () { });
        }, 800);
      }).catch(function (e) {
        go.disabled = false; go.textContent = '立即更新';
        toast(e.message || '下载发起失败');
      });
    };
  }

  /** 账号管理二级页：教务 + 学习通 + 解绑 */
  function fmtBytes(n) {
    if (n == null) return '—';
    if (n < 1024) return n + ' B';
    if (n < 1048576) return (n / 1024).toFixed(1) + ' KB';
    return (n / 1048576).toFixed(1) + ' MB';
  }

  function drawAccounts() {
    var st = state.status || {};
    subPage = 'accounts';
    var p = page(); p.innerHTML = '';
    p.appendChild(el(
      '<div class="head">' +
        '<button class="icon-btn" id="backBtn" aria-label="返回">' +
          '<svg viewBox="0 0 24 24"><path d="M15 18l-6-6 6-6"/></svg>' +
        '</button>' +
        '<h1 style="font-size:19px">账号管理</h1>' +
      '</div>'
    ));
    document.getElementById('backBtn').onclick = function () { drawMe(); };

    // 教务账号 + 解绑（同一栏）
    p.appendChild(el(
      '<div class="card">' +
        '<h2>教务系统</h2>' +
        '<div class="row" style="border:0">' +
          '<div class="main"><div class="t1">' + esc(st.name || (st.bound ? '已绑定' : '未绑定')) + '</div>' +
            '<div class="t2">' + esc(st.xh || '') + (st.className ? ' · ' + esc(st.className) : '') + '</div></div>' +
          '<button class="btn danger" id="btnUnbind" style="width:auto;padding:0 18px;height:36px;font-size:13px">解绑</button>' +
        '</div>' +
        '<div class="hintbox" style="margin-top:10px">解绑会清除本机的教务缓存。</div>' +
      '</div>'
    ));
    if (!st.bound) {
      document.getElementById('btnUnbind').hidden = true;
    }
    // 趣智校园绑定（余额/用水记录）—— 用户指定放账号管理
    var qzCard = el('<div class="card"><h2>趣智校园</h2><div id="accQz"><p class="sub">读取中…</p></div></div>');
    p.appendChild(qzCard);
    api('/qzStatus').then(function (st) {
      var body = document.getElementById('accQz');
      if (!body) return;
      body.innerHTML = '';
      if (st.bound) {
        body.appendChild(el(
          '<div class="row" style="border:0">' +
            '<div class="main"><div class="t1">已绑定</div>' +
              '<div class="t2">手机号 ' + esc(String(st.phone || '').replace(/^(\d{3})\d{4}(\d{4})$/, '$1****$2')) + '</div></div>' +
            '<span class="badge">已连接</span>' +
          '</div>'
        ));
        var un = el('<button class="btn danger">解除趣智绑定</button>');
        un.onclick = function () {
          api('/qzUnbind').then(function () { toast('已解绑'); drawAccounts(); });
        };
        body.appendChild(un);
      } else {
        body.appendChild(el(
          '<p class="sub" style="margin-bottom:12px">绑定可查余额，官方端可能需要重新登录。仅开阀可直接打开趣智小程序。</p>' +
          '<div class="field"><label>手机号</label><input id="aqzPhone" type="tel" inputmode="numeric" placeholder="趣智手机号" autocomplete="off"></div>' +
          '<div class="field"><label>验证码</label><input id="aqzSms" type="number" inputmode="numeric" placeholder="短信验证码" autocomplete="off"></div>' +
          '<button class="btn ghost" id="aqzSend" style="margin-bottom:10px">发送验证码</button>' +
          '<button class="btn" id="aqzBind">绑定</button>' +
          '<div style="margin-top:12px"><a id="aqzPwdToggle" style="color:var(--accent);font-size:13px;cursor:pointer">密码登录绑定</a></div>' +
          '<div id="aqzPwdForm" style="display:none;margin-top:10px">' +
            '<div class="field"><label>密码</label><input id="aqzPwd" type="password" placeholder="趣智密码" autocomplete="off"></div>' +
            '<button class="btn" id="aqzBindPwd">密码绑定</button>' +
          '</div>'
        ));
        body.querySelector('#aqzPwdToggle').onclick = function () {
          var f = body.querySelector('#aqzPwdForm');
          f.style.display = f.style.display === 'none' ? '' : 'none';
        };
        body.querySelector('#aqzBindPwd').onclick = function () {
          var ph = body.querySelector('#aqzPhone').value.trim();
          var pw = body.querySelector('#aqzPwd').value || '';
          if (!ph || !pw) { toast('手机号和密码都要填'); return; }
          var btn = this;
          btn.disabled = true; btn.textContent = '绑定中…';
          api('/qzBindPwd', { phone: ph, password: pw }).then(function () {
            toast('绑定成功'); drawAccounts();
          }).catch(function (e) {
            toast(e.message || '绑定失败');
            btn.disabled = false; btn.textContent = '密码绑定';
          });
        };
        body.querySelector('#aqzSend').onclick = function () {
          var ph = body.querySelector('#aqzPhone').value.trim();
          if (!ph) { toast('先填手机号'); return; }
          var btn = this;
          btn.disabled = true;
          api('/qzSendSms', { phone: ph }).then(function () {
            toast('验证码已发送');
            var n = 60;
            var timer = setInterval(function () {
              btn.textContent = n + 's';
              if (--n < 0) { clearInterval(timer); btn.textContent = '发送验证码'; btn.disabled = false; }
            }, 1000);
          }).catch(function (e) {
            toast(e.message || '发送失败'); btn.disabled = false;
          });
        };
        body.querySelector('#aqzBind').onclick = function () {
          var ph = body.querySelector('#aqzPhone').value.trim();
          var code = body.querySelector('#aqzSms').value.trim();
          if (!ph || !code) { toast('手机号和验证码都要填'); return; }
          var btn = this;
          btn.disabled = true; btn.textContent = '绑定中…';
          api('/qzBind', { phone: ph, smsCode: code }).then(function () {
            toast('绑定成功'); drawAccounts();
          }).catch(function (e) {
            toast(e.message || '绑定失败');
            btn.disabled = false; btn.textContent = '绑定';
          });
        };
      }
    }).catch(function () { });
    document.getElementById('btnUnbind').onclick = function () {
      if (!confirm('解除绑定会清掉本机保存的教务账密和课表缓存。\n手动添加的作业和自定义课程会保留。')) return;
      var btn = document.getElementById('btnUnbind');
      btn.disabled = true; btn.textContent = '正在解除…';
      api('/unbind').then(function () {
        state.tt = null; state.grades = null; state.exams = null; state.status = null;
        TERM_START = null; TERM_WEEKS = 18;
        toast('已解除绑定');
        loadStatus().then(function () { drawMe(); });
      }).catch(function (e) {
        toast(e.message || '解除失败');
        btn.disabled = false; btn.textContent = '解绑';
      });
    };

    // 学习通
    var cxCard = el('<div class="card"><h2>学习通</h2><div id="accCx"><p class="sub">读取中…</p></div></div>');
    p.appendChild(cxCard);
    api('/cxStatus').then(function (st2) {
      var body = document.getElementById('accCx');
      if (!body) return;
      body.innerHTML = '';
      if (st2.bound) {
        body.appendChild(el(
          '<div class="row" style="border:0">' +
            '<div class="main"><div class="t1">已绑定</div>' +
              '<div class="t2">学习板块自动读取作业</div></div>' +
            '<span class="badge">已连接</span>' +
          '</div>' +
          '<button class="btn danger" id="accCxUnbind">解除学习通绑定</button>'
        ));
        body.querySelector('#accCxUnbind').onclick = function () {
          api('/cxUnbind').then(function () { toast('已解绑'); drawAccounts(); });
        };
      } else {
        body.appendChild(el(
          '<p class="sub" style="margin-bottom:12px">用学习通账号（手机号）和密码绑定，' +
          '绑定后自动读取作业。</p>' +
          '<div class="field"><label>手机号</label><input id="accCxUser" type="tel" inputmode="numeric" placeholder="学习通手机号" autocomplete="off"></div>' +
          '<div class="field"><label>密码</label><input id="accCxPwd" type="password" placeholder="学习通密码" autocomplete="off"></div>'
        ));
        var b = el('<button class="btn">绑定学习通</button>');
        b.onclick = function () {
          var u = body.querySelector('#accCxUser').value.trim();
          var pw = body.querySelector('#accCxPwd').value;
          if (!u || !pw) { toast('手机号和密码都要填'); return; }
          b.disabled = true; b.textContent = '绑定中…';
          api('/cxBind', { phone: u, password: pw }).then(function () {
            toast('绑定成功');
            drawAccounts();
          }).catch(function (e) {
            toast(e.message || '绑定失败');
            b.disabled = false; b.textContent = '绑定学习通';
          });
        };
        body.appendChild(b);

      }
    }).catch(function () { });

    // 易校园水电绑定（账号管理内）—— 与趣智/学习通同款结构
    var yxCard = el('<div class="card"><h2>易校园水电</h2><div id="accYxy"><p class="sub">读取中…</p></div></div>');
    p.appendChild(yxCard);
    api('/yxyStatus').then(function (sty) {
      var ybody = document.getElementById('accYxy');
      if (!ybody) return;
      ybody.innerHTML = '';
      if (sty.bound) {
        ybody.appendChild(el(
          '<div class="row" style="border:0">' +
            '<div class="main"><div class="t1">已绑定</div>' +
              '<div class="t2">服务页可直接看余额</div></div>' +
            '<span class="badge">已连接</span>' +
          '</div>' +
          '<button class="btn danger" id="accYxyUnbind">解除易校园绑定</button>'
        ));
        ybody.querySelector('#accYxyUnbind').onclick = function () {
          api('/yxyLogout').then(function () { toast('已解绑'); drawAccounts(); })
            .catch(function (e) { toast(e.message || '解绑失败'); });
        };
      } else {
        ybody.appendChild(el(
          '<p class="sub" style="margin-bottom:12px">用易校园 App 的手机号验证码登录，' +
          '绑定后官方端可能需要重新登录。仅缴费可直接打开易校园。</p>' +
          '<div class="field"><label>手机号</label><input id="ayxyPhone" type="tel" inputmode="numeric" placeholder="易校园手机号" autocomplete="off"></div>' +
          '<div class="field"><label>验证码</label><input id="ayxySms" type="number" inputmode="numeric" placeholder="短信验证码" autocomplete="off"></div>' +
          '<button class="btn ghost" id="ayxySend" style="margin-bottom:10px">获取验证码</button>' +
          '<button class="btn" id="ayxyBind">登录并绑定</button>' +
          '<p class="muted" style="margin-top:10px;font-size:12px">或点下方按钮在网页里登录易校园后回来自动识别。</p>' +
          '<button class="btn ghost" id="ayxyWeb">网页登录易校园</button>'
        ));
        var ysent = false;
        ybody.querySelector('#ayxySend').onclick = function () {
          var ph = ybody.querySelector('#ayxyPhone').value.trim();
          if (!ph) { toast('先填手机号'); return; }
          var btn = this;
          btn.disabled = true;
          api('/yxySendSms', { phone: ph }).then(function () {
            toast('验证码已发送');
            ysent = true;
            var n = 60;
            var timer = setInterval(function () {
              btn.textContent = n + 's';
              if (--n < 0) { clearInterval(timer); btn.textContent = '获取验证码'; btn.disabled = false; }
            }, 1000);
          }).catch(function (e) {
            toast(e.message || '发送失败'); btn.disabled = false;
          });
        };
        ybody.querySelector('#ayxyBind').onclick = function () {
          var ph = ybody.querySelector('#ayxyPhone').value.trim();
          var code = ybody.querySelector('#ayxySms').value.trim();
          if (!ph || !code) { toast('手机号和验证码都要填'); return; }
          var btn = this;
          btn.disabled = true; btn.textContent = '登录中…';
          api('/yxyLoginByCode', { phone: ph, code: code }).then(function () {
            toast('绑定成功');
            drawAccounts();
          }).catch(function (e) {
            toast(e.message || '登录失败');
            btn.disabled = false; btn.textContent = '登录并绑定';
          });
        };
        ybody.querySelector('#ayxyWeb').onclick = function () {
          native('/yxyLogin').then(function () {
            loadStatus().then(function () { drawAccounts(); });
          }).catch(function (e) { toast(e.message); });
        };
      }
    }).catch(function () { });
    // U净登录（账号管理内）—— 验证码登录
    var ujCard = el('<div class="card"><h2>U净饮水</h2><div id="accUjing"><p class="sub">读取中…</p></div></div>');
    p.appendChild(ujCard);
    api('/ujingStatus').then(function (stu) {
      var ubody = document.getElementById('accUjing');
      if (!ubody) return;
      ubody.innerHTML = '';
      if (stu.bound) {
        var ph = stu.phone || '';
        ubody.appendChild(el(
          '<div class="row" style="border:0">' +
            '<div class="main"><div class="t1">已绑定</div>' +
              '<div class="t2">' + (ph ? '手机号 ' + esc(ph.replace(/^(\d{3})\d{4}(\d{4})$/, '$1****$2')) : '已登录') + '</div></div>' +
            '<span class="badge">已连接</span>' +
          '</div>' +
          '<button class="btn danger" id="accUjUnbind">解除U净绑定</button>'
        ));
        ubody.querySelector('#accUjUnbind').onclick = function () {
          api('/ujingUnbind').then(function () { toast('已解绑'); drawAccounts(); });
        };
      } else {
        ubody.appendChild(el(
          '<p class="sub" style="margin-bottom:12px">绑定用于查饮水记录，官方端可能需要重新登录。接水可直接打开 U净小程序。</p>' +
          '<div class="field"><label>手机号</label><input id="aujPhone" type="tel" inputmode="numeric" placeholder="U净手机号" autocomplete="off"></div>' +
          '<div class="field"><label>验证码</label><input id="aujSms" type="number" inputmode="numeric" placeholder="短信验证码" autocomplete="off"></div>' +
          '<button class="btn ghost" id="aujSend" style="margin-bottom:10px">获取验证码</button>' +
          '<button class="btn" id="aujBind">登录并绑定</button>'
        ));
        ubody.querySelector('#aujSend').onclick = function () {
          var ph = ubody.querySelector('#aujPhone').value.trim();
          if (!ph) { toast('先填手机号'); return; }
          var btn = this;
          btn.disabled = true;
          api('/ujingSendSms', { phone: ph }).then(function () {
            toast('已请求发送，短信通常几秒内到达；没收到等 1 分钟再试');
            var n = 60;
            var timer = setInterval(function () {
              btn.textContent = n + 's';
              if (--n < 0) { clearInterval(timer); btn.textContent = '获取验证码'; btn.disabled = false; }
            }, 1000);
          }).catch(function (e) {
            toast(e.message || '发送失败'); btn.disabled = false;
          });
        };
        ubody.querySelector('#aujBind').onclick = function () {
          var ph = ubody.querySelector('#aujPhone').value.trim();
          var code = ubody.querySelector('#aujSms').value.trim();
          if (!ph || !code) { toast('手机号和验证码都要填'); return; }
          var btn = this;
          btn.disabled = true; btn.textContent = '登录中…';
          api('/ujingLogin', { code: code }).then(function () {
            toast('绑定成功');
            drawAccounts();
          }).catch(function (e) {
            toast(e.message || '登录失败');
            btn.disabled = false; btn.textContent = '登录并绑定';
          });
        };
      }
    }).catch(function () { });

  }


  window.__reminderResume = function () {
    if (subPage === 'msgset') drawMsgSettings();
  };

  /** 消息设置（二级页）：同步间隔 + 上课提醒 */
  function drawMsgSettings() {
    subPage = 'msgset';
    var p = page(); p.innerHTML = '';
    p.appendChild(el(
      '<div class="head">' +
        '<button class="icon-btn" id="backBtn" aria-label="返回">' +
          '<svg viewBox="0 0 24 24"><path d="M15 18l-6-6 6-6"/></svg>' +
        '</button>' +
        '<h1 style="font-size:19px">消息设置</h1>' +
      '</div>'
    ));
    document.getElementById('backBtn').onclick = function () { drawMe(); };
    if (!window.__backMsgOrig) {
      window.__backMsgOrig = window.__back;
      window.__back = function () {
        if (subPage === 'msgset') { drawMe(); return true; }
        return window.__backMsgOrig();
      };
    }

    var card = el('<div class="card"><p class="sub">读取中…</p></div>');
    p.appendChild(card);
    api('/msgSettings', {}).then(function (d) {
      if (subPage !== 'msgset') return;
      card.innerHTML = '';

      // —— 同步间隔 ——
      var s1 = el(
        '<div style="margin-bottom:16px">' +
          '<div class="t1" style="font-size:14px;font-weight:600;margin-bottom:8px">数据自动同步</div>' +
          '<p class="sub" style="margin-bottom:10px">后台按所选间隔尝试同步教务课表，需要网络，系统可能延迟；每次打开模式不在后台同步。手动刷新不受限制。</p>' +
          '<div id="syncOpts" style="display:flex;gap:8px;flex-wrap:wrap"></div>' +
        '</div>'
      );
      card.appendChild(s1);
      var syncOpts = [['0','每次打开软件'],['30','半小时'],['60','一小时'],['360','六小时']];
      var syncBox = s1.querySelector('#syncOpts');
      syncOpts.forEach(function (o) {
        var b = el('<button class="mini-btn opt-pill" data-v="' + o[0] + '">' + o[1] + '</button>');
        if (String(d.syncIntervalMin) === o[0]) b.classList.add('on');
        b.onclick = function () {
          syncBox.querySelectorAll('button').forEach(function (x) { x.classList.remove('on'); });
          b.classList.add('on');
          api('/msgSettings', { syncIntervalMin: +o[0] }).then(function () {
            toast('同步间隔已设为：' + o[1]); drawMsgSettings();
          }).catch(function (e) { toast(e.message || '保存失败'); drawMsgSettings(); });
        };
        syncBox.appendChild(b);
      });

      // —— 上课提醒 ——
      var s2 = el(
        '<div style="margin-top:16px;padding-top:12px;border-top:.5px solid var(--rule)">' +
          '<div class="t1" style="font-size:14px;font-weight:600;margin-bottom:8px">上课提醒</div>' +
          '<p class="sub" style="margin-bottom:10px">下节课开始前提前推送通知。</p>' +
          '<div id="remOpts" style="display:flex;gap:8px;flex-wrap:wrap"></div>' +
        '</div>'
      );
      card.appendChild(s2);
      var remOpts = [['5','5分钟'],['10','10分钟'],['15','15分钟'],['20','20分钟'],['30','30分钟']];
      var remBox = s2.querySelector('#remOpts');
      remOpts.forEach(function (o) {
        var b = el('<button class="mini-btn opt-pill" data-v="' + o[0] + '">' + o[1] + '</button>');
        if (String(d.reminderLeadMin) === o[0]) b.classList.add('on');
        b.onclick = function () {
          remBox.querySelectorAll('button').forEach(function (x) { x.classList.remove('on'); });
          b.classList.add('on');
          api('/msgSettings', { reminderLeadMin: +o[0] }).then(function () {
            toast('上课提醒已设为提前 ' + o[0] + ' 分钟'); drawMsgSettings();
          }).catch(function (e) { toast(e.message || '保存失败'); drawMsgSettings(); });
        };
        remBox.appendChild(b);
      });
      var toggle = el('<button class="btn" style="margin-top:12px">' + (d.reminderEnabled ? '关闭上课提醒' : '开启上课提醒') + '</button>');
      toggle.onclick = function () {
        toggle.disabled = true;
        api('/msgSettings', { reminderEnabled: !d.reminderEnabled }).then(drawMsgSettings)
          .catch(function (e) { toast(e.message || '保存失败'); toggle.disabled = false; });
      };
      s2.appendChild(toggle);
      function timeLabel(at) { return at ? new Date(at).toLocaleString('zh-CN', { timeZone: 'Asia/Shanghai' }) + '（北京时间）' : '暂无'; }
      var stateText = !d.reminderEnabled ? '提醒已关闭' :
        !d.termConfirmed ? '待确认学期：请在学期设置中确认第一周，确认前不发送课程提醒。' :
        !d.notificationsAllowed ? '通知未开启：请允许应用通知，并开启「上课提醒」通知渠道。' :
        d.scheduleMode === 'error' ? '提醒调度失败，请重新开启提醒或重启应用后检查。' :
        d.nextReminderAt ? '下次计划提醒：' + timeLabel(d.nextReminderAt) : '当前学期没有待提醒课程。';
      var status = el('<div class="hintbox" style="margin-top:12px"><p>' + esc(stateText) + '</p>' +
        '<p>' + (d.exactAllowed ? '已允许按课程时间调度。' : '未允许精确提醒：系统可能延迟，超过上课时间的提醒将跳过。') + '</p>' +
        '<p>提醒使用本地课表；断网时仍可运行。设备关机、强制停止或厂商省电限制可能影响送达。</p></div>');
      s2.appendChild(status);
      var controls = el('<div style="display:flex;gap:8px;flex-wrap:wrap;margin-top:12px">' +
        '<button class="mini-btn" data-action="permission">通知设置</button>' +
        '<button class="mini-btn" data-action="exact">精确提醒设置</button>' +
        '<button class="mini-btn" data-action="term">确认学期</button>' +
        '<button class="mini-btn" data-action="test">发送测试通知</button></div>');
      s2.appendChild(controls);
      controls.querySelector('[data-action="permission"]').onclick = function () {
        native('/notificationSettings').catch(function (e) { toast(e.message || '无法打开通知设置'); });
      };
      var exactBtn = controls.querySelector('[data-action="exact"]');
      exactBtn.hidden = d.exactAllowed;
      exactBtn.onclick = function () { native('/exactAlarmSettings').catch(function (e) { toast(e.message || '无法打开精确提醒设置'); }); };
      controls.querySelector('[data-action="term"]').onclick = function () { loadStatus().then(drawTermSettings); };
      controls.querySelector('[data-action="test"]').onclick = function () {
        api('/testReminder').then(function (r) { toast(r.sent ? '测试通知已提交给系统，请查看通知栏' : '未发送，请检查通知权限和渠道设置'); })
          .catch(function (e) { toast(e.message || '测试通知发送失败'); });
      };
      var syncStatus = el('<div class="hintbox" style="margin-top:16px">' +
        '<p>课表最后同步成功：' + esc(timeLabel(d.timetableAt)) + '</p>' +
        '<p>最近同步尝试：' + esc(timeLabel(d.syncAttemptAt)) + '</p>' +
        '<p>' + esc(d.syncError || (d.timetableAt ? '当前使用该次同步的课表；本地编辑不会更新此时间。' : '尚未同步教务课表。')) + '</p>' +
        (d.syncError && d.timetableAt ? '<p>同步未成功，仍使用上次缓存。请确认是否有调课。</p>' : '') +
        '<button class="mini-btn">立即同步课表</button></div>');
      if (d.balanceAlerts) {
        var alerts = el('<section><h2>低余额提醒</h2><p class="sub">低于 10 元时提醒一次，约每小时检查。</p></section>');
        [['utilities','宿舍水电'],['wallet','洗澡热水']].forEach(function (item) {
          var enabled = d.balanceAlerts[item[0]];
          var label = el('<label class="row"><span class="main"></span><input type="checkbox"></label>');
          label.querySelector('span').textContent = item[1] + (enabled == null ? ' · 待绑定' : '');
          var control = label.querySelector('input');
          control.checked = enabled === true;
          control.disabled = enabled == null;
          control.onchange = function () {
            control.disabled = true;
            api('/msgSettings', {balanceAlertKind:item[0], enabled:control.checked}).then(drawMsgSettings)
              .catch(function (e) { control.checked = !control.checked; control.disabled = false; toast(e.message); });
          };
          alerts.appendChild(label);
        });
        if (!d.balanceNotificationsAllowed && Object.values(d.balanceAlerts).includes(true)) {
          var permission = el('<button class="mini-btn">允许余额通知</button>');
          permission.onclick = function () { native('/notificationSettings',{channel:'balance'}).catch(function (e) { toast(e.message); }); };
          alerts.appendChild(permission);
        }
        card.appendChild(alerts);
      }
      s1.appendChild(syncStatus);
      syncStatus.querySelector('button').onclick = function () {
        this.disabled = true; this.textContent = '同步中…';
        api('/retryTimetableSync').then(function () { state.tt = null; toast('课表已同步'); drawMsgSettings(); })
          .catch(function () { toast('同步未成功，请查看状态；登录失效时请重新绑定'); drawMsgSettings(); });
      };

    }).catch(function (e) {
      card.innerHTML = '<p class="sub">' + esc(e.message || '读取失败') + '</p>';
    });
  }


  /** 编辑自定义课程弹窗（管理页+课表页共用，按索引更新 localStorage） */
  function editCourseDialog(idx) {
    var cur = loadCustom();
    var c = cur[idx];
    if (!c) { toast('记录不存在'); return; }
    var days = ['周一','周二','周三','周四','周五','周六','周日'];
    var mask = el(
      '<div style="position:fixed;inset:0;background:var(--scrim);z-index:220;display:flex;align-items:flex-end">' +
        '<div style="background:var(--card);width:100%;border-radius:20px 20px 0 0;padding:20px 18px calc(20px + env(safe-area-inset-bottom));max-height:86vh;overflow:auto">' +
          '<h2 style="margin:0 0 4px;font-size:18px">编辑课程</h2>' +
          '<div class="field"><label>课程名称</label><input id="ecN" value="' + esc(c.courseName) + '"></div>' +
          '<div class="field"><label>星期几</label><select id="ecD">' +
            [1,2,3,4,5,6,7].map(function (d) {
              return '<option value="' + d + '"' + (c.weekday === d ? ' selected' : '') + '>' + days[d-1] + '</option>';
            }).join('') + '</select></div>' +
          '<div class="field"><label>开始节次</label><input id="ecS" type="number" min="1" max="12" value="' + c.start + '"></div>' +
          '<div class="field"><label>结束节次</label><input id="ecE" type="number" min="1" max="12" value="' + c.end + '"></div>' +
          '<div class="field"><label>地点（可选）</label><input id="ecR" value="' + esc(c.classroom || '') + '"></div>' +
          '<div class="field"><label>教师（可选）</label><input id="ecT" value="' + esc(c.teacher || '') + '"></div>' +
          '<div class="field"><label>备注（可选）</label><input id="ecNote" value="' + esc(c.note || '') + '"></div>' +
          '<div class="field"><label>周次（如 1-16 或 每周）</label><input id="ecW" value="' + esc(c.rawZcd || (c.weeks || []).join(',')) + '"></div>' +
          '<button class="btn" id="ecSave2">保存修改</button>' +
          '<button class="btn ghost" id="ecCancel2" style="margin-top:10px">取消</button>' +
        '</div></div>'
    );
    document.body.appendChild(mask);
    mask.querySelector('#ecCancel2').onclick = function () { mask.remove(); };
    mask.onclick = function (e) { if (e.target === mask) mask.remove(); };
    mask.querySelector('#ecSave2').onclick = function () {
      var name = mask.querySelector('#ecN').value.trim();
      if (!name) { toast('课程名要填'); return; }
      var start = Math.max(1, Math.min(+mask.querySelector('#ecS').value || c.start, 12));
      var end = Math.max(start, Math.min(+mask.querySelector('#ecE').value || start, 12));
      var rawW = mask.querySelector('#ecW').value.trim() || '1-30周';
      var room = mask.querySelector('#ecR').value.trim();
      var weeks = [];
      rawW.replace(/每周|all/gi, '1-30').split(',').forEach(function (seg) {
        var m = seg.match(/(\d+)\s*[-–~]\s*(\d+)/);
        if (m) { for (var i = +m[1]; i <= +m[2]; i++) if (i >= 1 && i <= 30) weeks.push(i); }
        else { var one = parseInt(seg, 10); if (one >= 1 && one <= 30) weeks.push(one); }
      });
      if (!weeks.length) for (var i2 = 1; i2 <= 30; i2++) weeks.push(i2);
      cur[idx] = {
        id: cur[idx].id, custom: true,
        courseName: name,
        teacher: mask.querySelector('#ecT').value.trim(),
        note: mask.querySelector('#ecNote').value.trim(),
        classroom: room,
        weekday: +mask.querySelector('#ecD').value,
        start: start, end: end,
        weeks: weeks, rawZcd: rawW, parity: 'NONE', credit: '', courseType: '自定义'
      };
      saveCustom(cur);
      mask.remove();
      toast('已保存');
      state.tt = null;
      if (state.tab === 'schedule') { loadTimetable(); } else { drawCourseManager(); }
    };
  }

  /** 自定义课程管理（二级页）：编辑添加 + 一键删除全部 */
  function drawCourseManager() {
    subPage = 'courses';
    var p = page(); p.innerHTML = '';
    p.appendChild(el(
      '<div class="head">' +
        '<button class="icon-btn" id="backBtn" aria-label="返回">' +
          '<svg viewBox="0 0 24 24"><path d="M15 18l-6-6 6-6"/></svg>' +
        '</button>' +
        '<h1 style="font-size:19px">自定义课程</h1>' +
      '</div>'
    ));
    document.getElementById('backBtn').onclick = function () { drawMe(); };

    var card = el('<div class="card"><h2>添加课程</h2>' +
      '<div class="field"><label>课程名称</label><input id="cmName" placeholder="如：班会"></div>' +
      '<div class="field"><label>星期几</label><select id="cmDay">' +
        '<option value="1">周一</option><option value="2">周二</option>' +
        '<option value="3">周三</option><option value="4">周四</option>' +
        '<option value="5">周五</option><option value="6">周六</option>' +
        '<option value="7">周日</option></select></div>' +
      '<div class="field"><label>开始节次</label><input id="cmStart" type="number" min="1" max="12" value="1"></div>' +
      '<div class="field"><label>结束节次</label><input id="cmEnd" type="number" min="1" max="12" value="2"></div>' +
      '<div class="field"><label>地点（可选）</label><input id="cmRoom" placeholder="如：5-101"></div>' +
      '<div class="field"><label>教师（可选）</label><input id="cmTeacher" placeholder="授课教师"></div>' +
      '<div class="field"><label>备注（可选）</label><input id="cmNote" placeholder="备注"></div>' +
      '<div class="field"><label>周次（如 1-16；留空=每周）</label><input id="cmWeeks" placeholder="每周"></div>' +
      '<button class="btn" id="cmAdd">添加到课表</button>' +
      '<div class="hintbox" style="margin-top:12px">自定义课程保存在本机，教务重新同步不会清除。</div>' +
      '</div>');
    p.appendChild(card);

    var listCard = el('<div class="card"><h2>已添加 <span id="cmCount"></span></h2>' +
      '<div id="cmList"></div>' +
      '<button class="btn danger" id="cmClearAll" style="margin-top:10px">一键删除全部</button>' +
      '</div>');
    p.appendChild(listCard);

    function renderList() {
      var list = loadCustom();
      var cnt = document.getElementById('cmCount');
      if (cnt) cnt.textContent = '· ' + list.length + ' 门';
      var el2 = document.getElementById('cmList');
      el2.innerHTML = '';
      if (!list.length) {
        el2.appendChild(el('<p class="sub">还没有自定义课程</p>'));
        document.getElementById('cmClearAll').style.display = 'none';
        return;
      }
      document.getElementById('cmClearAll').style.display = '';
      var days = ['一','二','三','四','五','六','日'];
      list.forEach(function (c, i) {
        var row = el(
          '<div class="row">' +
            '<div class="main" data-edit="' + i + '" style="cursor:pointer"><div class="t1">' + esc(c.courseName) + '</div>' +
              '<div class="t2">周' + days[c.weekday - 1] + ' · ' + c.start + '-' + c.end + ' 节' +
                (c.classroom ? ' · ' + esc(c.classroom) : '') +
                (c.teacher ? ' · ' + esc(c.teacher) : '') + '</div></div>' +
            (c.note ? '<div class="t2" style="color:var(--faint)">' + esc(c.note) + '</div>' : '') +
            '<button class="mini-btn" data-edit2="' + i + '" style="margin-right:8px">编辑</button>' +
            '<button class="mini-btn danger" data-i="' + i + '">删</button>' +
          '</div>'
        );
        row.querySelector('[data-edit]').onclick = function () { editCourseDialog(i); };
        row.querySelector('[data-edit2]').onclick = function () { editCourseDialog(i); };
        el2.appendChild(row);
      });
      el2.querySelectorAll('[data-i]').forEach(function (btn) {
        btn.onclick = function () {
          var cur = loadCustom();
          cur.splice(+this.dataset.i, 1);
          saveCustom(cur);
          renderList();
        };
      });
    }
    renderList();

    document.getElementById('cmAdd').onclick = function () {
      var name = document.getElementById('cmName').value.trim();
      if (!name) { toast('课程名要填'); return; }
      var day = +document.getElementById('cmDay').value;
      var start = Math.max(1, +document.getElementById('cmStart').value || 1);
      var end = Math.max(start, +document.getElementById('cmEnd').value || start);
      var room = document.getElementById('cmRoom').value.trim();
      var rawW = document.getElementById('cmWeeks').value.trim() || '1-30周';

      var weeks = [];
      rawW.replace(/每周|all/gi, '1-30').split(',').forEach(function (seg) {
        var m = seg.match(/(\d+)\s*[-–~]\s*(\d+)/);
        if (m) { for (var i = +m[1]; i <= +m[2]; i++) if (i >= 1 && i <= 30) weeks.push(i); }
        else { var one = parseInt(seg, 10); if (one >= 1 && one <= 30) weeks.push(one); }
      });
      if (!weeks.length) for (var i2 = 1; i2 <= 30; i2++) weeks.push(i2);

      var list = loadCustom();
      list.push({
        courseName: name,
        teacher: document.getElementById('cmTeacher').value.trim(),
        note: document.getElementById('cmNote').value.trim(),
        classroom: room,
        weekday: day, start: start, end: end,
        weeks: weeks, rawZcd: rawW, parity: 'NONE',
        credit: '', courseType: '自定义'
      });
      saveCustom(list);
      toast('已添加，回课表可见');
      renderList();
    };

    document.getElementById('cmClearAll').onclick = function () {
      if (!confirm('删除全部 ' + loadCustom().length + ' 门自定义课程？')) return;
      saveCustom([]);
      toast('已全部删除');
      renderList();
    };
  }

  /** 学期设置二级页面 */
  function drawTermSettings() {
    var st = state.status || {};
    var p = page(); p.innerHTML = '';
    p.appendChild(el(
      '<div class="head">' +
        '<button class="icon-btn" id="backBtn" aria-label="返回">' +
          '<svg viewBox="0 0 24 24"><path d="M15 18l-6-6 6-6"/></svg>' +
        '</button>' +
        '<h1 style="font-size:19px">学期设置</h1>' +
      '</div>'
    ));
    document.getElementById('backBtn').onclick = function () { drawMe(); };
    subPage = 'termset';

    // ---- 切换学期（看下学期 / 上学期） ----
    var st2 = state.status || {};
    var selXnm = st2.selectedXnm || '';
    var selXqm = st2.selectedXqm || '';
    var termLabel = function (xnm, xqm) {
      var y = parseInt(xnm, 10);
      var n = (xqm === '3') ? '第一学期' : '第二学期';
      return (isNaN(y) ? xnm : (y + '-' + (y + 1))) + ' 学年 · ' + n;
    };
    var termCard = el(
      '<div class="card">' +
        '<h2>当前查看学期</h2>' +
        '<div class="row" style="border:0;padding-top:0">' +
          '<div class="main"><div class="t1" id="termNow">' +
            (selXnm ? esc(termLabel(selXnm, selXqm)) : '跟随当前学期') +
          '</div><div class="t2" id="termNowSub">' +
            (selXnm ? '手动指定 · 可在下方切换' : '系统自动判断（按日期）') +
          '</div></div>' +
        '</div>' +
        '<button class="btn ghost" id="btnSwitchTerm" style="margin-top:4px">切换学期</button>' +
      '</div>'
    );
    p.appendChild(termCard);
    document.getElementById('btnSwitchTerm').onclick = function () {
      api('/termOptions', {}).then(function (o) {
        var items = o.items || [];
        var mask = el(
          '<div style="position:fixed;inset:0;background:var(--scrim);z-index:220;display:flex;align-items:flex-end">' +
            '<div style="background:var(--card);width:100%;border-radius:20px 20px 0 0;padding:20px 18px calc(20px + env(safe-area-inset-bottom));max-height:86vh;overflow-y:auto">' +
              '<h2 style="margin:0 0 4px;font-size:18px">切换学期</h2>' +
              '<p class="sub" style="margin:0 0 14px">选择要查看的学期，课表/成绩/考试会按该学期加载。</p>' +
              '<div id="termList"></div>' +
              '<button class="btn ghost" id="termCancel" style="margin-top:12px">取消</button>' +
            '</div></div>'
        );
        document.body.appendChild(mask);
        mask.querySelector('#termCancel').onclick = function () { mask.remove(); };
        mask.onclick = function (e) { if (e.target === mask) mask.remove(); };
        var listEl = mask.querySelector('#termList');

        function pick(xnm, xqm, label, isCurrent) {
          var row = el(
            '<div class="row linkrow" style="cursor:pointer">' +
              '<div class="main"><div class="t1">' + esc(label) + '</div>' +
                '<div class="t2">' + (xnm === selXnm && xqm === selXqm ? '当前选中' : (isCurrent ? '系统当前学期' : '')) + '</div></div>' +
              '<div class="chev">›</div>' +
            '</div>'
          );
          row.onclick = function () {
            mask.remove();
            toast('正在切换…');
            api('/selectTerm', { xnm: xnm, xqm: xqm }).then(function () {
              state.tt = null; state.grades = null; state.exams = null;
              loadStatus().then(function () {
                toast('已切换到 ' + label + '，请确认开学日期');
                drawTermSettings();
              });
            }).catch(function (e) { toast(e.message || '切换失败'); });
          };
          listEl.appendChild(row);
        }

        // 系统当前学期（跟随）
        pick('', '', '跟随当前学期（' + termLabel(o.currentXnm, o.currentXqm) + '）', true);
        items.forEach(function (it) {
          pick(it.xnm, it.xqm, it.label, it.xnm === o.currentXnm && it.xqm === o.currentXqm);
        });
      }).catch(function (e) { toast(e.message || '读取学期列表失败'); });
    };

    var card = el(
      '<div class="card">' +
        '<h2>' + (selXnm ? esc(termLabel(selXnm, selXqm)) + ' 开学日期' : '本学期开学日期') + '</h2>' +
        '<div class="field"><label>开学时间（选开学第一周的任意一天，自动对齐到那一周）</label>' +
          '<input id="inStart" type="date" value="' + esc(st.termStart || '') + '"></div>' +
        '<div class="field"><label>学期共几周</label>' +
          '<input id="inWeeks" type="number" inputmode="numeric" min="1" max="30" value="' + (st.termWeeks || 18) + '"></div>' +
        '<button class="btn" id="btnSaveSet">保存</button>' +
        '<div class="hintbox" style="margin-top:12px">' +
          '每个学期的开学时间各不相同，切到哪个学期就为哪个学期单独保存一次。' +
          '保存后该学期的「第几周」立即生效；确认前暂停该学期的上课提醒。' +
        '</div>' +
        '<p class="muted" style="margin-top:14px">' +
          (st.termConfirmed
            ? '本学期起始：' + esc(st.termStart || '未设置') + '（已确认）· 共 ' + (st.termWeeks || 18) + ' 周 · 今天是第 ' + currentWeek() + ' 周'
            : '本学期开学日期尚未确认 · 默认 ' + (st.termWeeks || 18) + ' 周（请在上方填写并保存）') +
        '</p>' +
        (selXnm ? '<p class="muted" style="margin-top:6px">⚠️ 当前正在查看：' + esc(termLabel(selXnm, selXqm)) + '（非系统当前学期，上课提醒已暂停）</p>' : '') +
      '</div>'
    );
    p.appendChild(card);
    document.getElementById('btnSaveSet').onclick = function () {
      var s = (document.getElementById('inStart').value || '').trim();
      var w = parseInt(document.getElementById('inWeeks').value, 10) || 18;
      if (w < 1 || w > 30) { toast('周数要在 1 到 30 之间'); return; }
      api('/saveSettings', { termStart: s, termWeeks: w }).then(function (d) {
        state.status = d;
        TERM_START = d.termStart || null; TERM_WEEKS = d.termWeeks;
        state.week = null;
        toast('已保存，正在加载课表');
        state.tt = null;
        switchTab('schedule');
        loadTimetable(true);
      }).catch(function (e) { toast(e.message); });
    };
  }

  function doBind() {
    var xh = (document.getElementById('inXh').value || '').trim();
    var pwd = document.getElementById('inPwd').value || '';
    if (!xh || !pwd) { toast('学号和密码都要填'); return; }
    var btn = document.getElementById('btnBind');
    btn.disabled = true; btn.textContent = '登录中…';
    api('/bind', { username: xh, password: pwd }).then(function (d) {
      state.status = d;
      TERM_START = d.termStart || null; TERM_WEEKS = d.termWeeks || 18;
      btn.textContent = '登录成功，正在同步…';
      return api('/sync').then(function () {
        toast('绑定成功，请先确认学期设置');
        // 先确认开学时间/周数（学期设置页保存时会切课表并强刷）
        state.tt = null; state.grades = null; state.exams = null;
        loadStatus().then(function () {
          drawTermSettings();
        });
      });
    }).catch(function (e) {
      toast(e.message || '登录失败');
      btn.disabled = false; btn.textContent = '登录并同步';
    });
  }

  // ---------------- 数据加载 ----------------

  function loadStatus() {
    return api('/status').then(function (d) {
      state.status = d;
      TERM_START = d.termStart || null;
      TERM_WEEKS = d.termWeeks || 18;
      restoreCustomWorks();   // 手动作业：localStorage 空时从原生备份恢复
      return restoreCustom();
    }).catch(function () { });
  }

  function loadTimetable(force) {
    if (state.tt && !force) { drawSchedule(); return; }
    api('/timetable', { refresh: !!force }).then(function (d) {
      // 缓存里可能带着以前"烤"进去的自定义槽位（custom:true），一律丢弃；
      // 自定义课由 loadCustom() 实时提供，避免删除后仍显示的僵尸块
      d.slots = (d.slots || []).filter(function (x) { return !x.custom; });
      state.tt = d;
      loadStatus().then(function () { if (state.tab === 'schedule') drawSchedule(); });
      if (state.tab === 'schedule') drawSchedule();
    }).catch(function (e) {
      toast(e.message || '课表加载失败');
      if (e.kind === 'auth') { state.tt = null; if (state.tab === 'schedule') drawSchedule(); }
    });
  }

  function loadGrades(force) {
    if (state.grades && !force) { drawGrades(); return; }
    api('/grades', {}).then(function (d) {
      state.grades = d;
      if (state.tab === 'grades') drawGrades();
    }).catch(function (e) {
      toast(e.message || '成绩加载失败');
      state.grades = { items: [], gpa: '—', totalCredit: 0 };
      if (state.tab === 'grades') drawGrades();
    });
  }

  function loadExams(force) {
    if (state.exams && !force) { drawExams(); return; }
    api('/exams', {}).then(function (d) {
      state.exams = d;
      if (state.tab === 'exams') drawExams();
    }).catch(function (e) {
      toast(e.message || '考试加载失败');
      state.exams = { items: [] };
      if (state.tab === 'exams') drawExams();
    });
  }

  // ---------------- 路由 ----------------

  /** 二级页返回栈：记录进入二级页前的 tab，供系统返回键回退 */
  var subPage = null;   // 'accounts' | 'termset' | null

  function switchTab(tab) {
    subPage = null;
    state.tab = tab;
    document.querySelectorAll('#tabbar button').forEach(function (b) {
      b.classList.toggle('on', b.dataset.tab === tab);
    });
    if (tab === 'schedule') drawSchedule();
    else if (tab === 'study') drawStudy();
    else if (tab === 'workbench') drawWorkbench();
    else if (tab === 'services') drawServices();
    else if (tab === 'me') drawMe();
    page().scrollTop = 0;
  }

  document.getElementById('tabbar').addEventListener('click', function (e) {
    var b = e.target.closest('button[data-tab]');
    if (b) switchTab(b.dataset.tab);
  });

  var cardNavigationReady = false;
  var pendingCardNavigation = null;
  var pendingTabNavigation = null;

  // 启动

  loadStatus().then(function () {
    switchTab('schedule');
    cardNavigationReady = true;
    if (pendingCardNavigation) { window.__openCard(pendingCardNavigation); pendingCardNavigation = null; }
    else if (pendingTabNavigation) { switchTab(pendingTabNavigation); pendingTabNavigation = null; }
    if (state.status && state.status.bound) {
      loadTimetable();
      // 按同步设置尝试更新；失败状态可在消息设置中查看
      api('/autoSync', {}).then(function (r) {
        if (r && r.synced) {
          // 同步成功后把内存态清掉，切页时自动走新缓存
          state.tt = null; state.grades = null; state.exams = null;
          loadTimetable();
        }
      }).catch(function () { });
    }
    // 每天首次打开：静默检查一次更新（localStorage 记日期，发现新版弹窗）
    // 失败完全静默 —— 不弹"检查失败"，不打扰使用
    (function () {
      var today = new Date().toISOString().slice(0, 10);
      if (localStorage.getItem('updLastCheck') === today) return;
      localStorage.setItem('updLastCheck', today);
      setTimeout(function () {
        checkUpdate().then(function (d) {
          if (d && !d.upToDate) showUpdateDialog(d, false);
        }).catch(function () { });   // 自动检查完全静默
      }, 4000);   // 开屏 4 秒后再查，避免抢首屏
    })();
  });

  // 预览/自动化测试出口（App 内无副作用，仅切 tab）
  window.__openCard = function (kind) {
    if (['course', 'wallet', 'utilities'].indexOf(kind) < 0) return;
    if (!cardNavigationReady) { pendingCardNavigation = kind; pendingTabNavigation = null; return; }
    if (kind === 'course') { switchTab('schedule'); return; }
    switchTab('services');
    if (kind === 'wallet') drawQzPage();
    if (kind === 'utilities') drawElec();
  };
  window.__setTab = function (t) {
    if (['schedule', 'services', 'study', 'me', 'workbench'].indexOf(t) < 0) return;
    if (!cardNavigationReady) { pendingTabNavigation = t; pendingCardNavigation = null; return; }
    switchTab(t);
  };

  /**
   * 后台同步模式（航院通 bgStep/bgState 同款）：
   * SyncJob 用隐形 WebView 加载本页后调 __bgStart()，
   * JS 静默跑完同步流程，__bgState() 返回 'running' 或结果 JSON。
   */
  var bgState = 'idle';
  window.__bgStart = function () {
    if (bgState === 'running') return;
    bgState = 'running';
    api('/autoSync', {}).then(function (r) {
      bgState = JSON.stringify(r);
    }).catch(function (e) {
      bgState = JSON.stringify({ synced: false, error: e.message });
    });
  };
  window.__bgState = function () { return bgState; };

  /**
   * 系统返回键协调：在二级页时回一级页，返回 true 表示"已处理"；
   * 在一级页时返回 false，原生再决定是否退 App。
   */
  window.__back = function () {
    if (subPage === 'accounts' || subPage === 'termset' || subPage === 'courses' || subPage === 'qz' || subPage === 'msgset' || subPage === 'ujing' || subPage === 'eval') {
      drawMe();
      return true;
    }
    return false;
  };
  // 水电二级页返回（drawElec 内部已包装 __backElecOrig 链）

  // 一级页双击退出：让原生 Back.exitApp 处理
  if (!window.__back) { /* placeholder */ }
  window.__backOriginal = window.__back;
  window.__back = function () {
    var r = window.__backOriginal();
    if (!r && window.Back && typeof Back.exitApp === 'function') {
      Back.exitApp();
      return true;
    }
    return r;
  };
})();

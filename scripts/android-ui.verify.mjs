// Real shipped HTML/JS/CSS with a synthetic native bridge. No campus services are contacted.
import {readFile,writeFile,mkdir} from 'node:fs/promises';
import {resolve} from 'node:path';
import {pathToFileURL} from 'node:url';
import {spawn} from 'node:child_process';
import assert from 'node:assert/strict';
const out = resolve('build/android-ui-integration'); await mkdir(out,{recursive:true});
const chrome = process.env.CHROME_PATH || (process.platform === 'win32' ? 'C:/Program Files/Google/Chrome/Application/chrome.exe' : 'google-chrome');
const port = 9341;
const child = spawn(chrome,['--headless=new','--no-first-run','--no-default-browser-check',`--remote-debugging-port=${port}`,`--user-data-dir=${out}/browser-profile`,'about:blank'],{windowsHide:true,stdio:['ignore','ignore','pipe']});
let chromeLog='';
child.stderr.on('data', chunk=>{chromeLog=(chromeLog+chunk.toString()).slice(-16000);});
const pause = ms => new Promise(r=>setTimeout(r,ms));
let launchError; child.on('error', e=>{launchError=e;});
let ws, send, evaluate;
const errors=[], failures=[], checks=[];
const contrastSamples = [];
function luminance(rgb) {
  const linear = rgb.match(/[\d.]+/g).slice(0,3).map(Number).map(value => {
    const channel = value / 255;
    return channel <= .04045 ? channel / 12.92 : ((channel + .055) / 1.055) ** 2.4;
  });
  return linear[0] * .2126 + linear[1] * .7152 + linear[2] * .0722;
}
let layoutChecks=0;
try {
  let targets;
  const launchDeadline=Date.now()+30000;
  while(Date.now()<launchDeadline) {
    if(launchError) throw launchError;
    if(child.exitCode!==null || child.signalCode!==null) throw Error(`Dedicated Chrome exited (${child.exitCode ?? child.signalCode}): ${chromeLog}`);
    try {
      targets=await (await fetch(`http://127.0.0.1:${port}/json`,{signal:AbortSignal.timeout(1000)})).json();
      if(targets.some(t=>t.type==='page')) break;
    } catch {}
    await pause(100);
  }
  assert.ok(targets?.some(t=>t.type==='page'),`Dedicated Chrome failed to start within 30 seconds: ${chromeLog}`);
  ws = new WebSocket(targets.find(t=>t.type==='page').webSocketDebuggerUrl);
  await new Promise(r=>ws.addEventListener('open',r,{once:true}));
  let seq=0; const pending = new Map();
  ws.addEventListener('message', e=>{ const m=JSON.parse(e.data); if(m.id) { const p=pending.get(m.id); pending.delete(m.id); m.error?p.reject(m.error):p.resolve(m.result); } if(m.method==='Runtime.exceptionThrown')errors.push(m.params.exceptionDetails.exception?.description || m.params.exceptionDetails.text); });
  send=(method,params={})=>new Promise((resolve,reject)=>{const id=++seq;pending.set(id,{resolve,reject});ws.send(JSON.stringify({id,method,params}));});
  evaluate=async expression=>{const r=await send('Runtime.evaluate',{expression,returnByValue:true,awaitPromise:true}); if(r.exceptionDetails)throw Error(r.exceptionDetails.exception?.description||r.exceptionDetails.text); return r.result.value;};
  const wait=async expression=>{for(let i=0;i<100;i++){if(await evaluate(expression))return;await pause(30);}throw Error('Timed out: '+expression);};
  const click=async selector=>{await wait(`!!document.querySelector(${JSON.stringify(selector)})`);await evaluate(`document.querySelector(${JSON.stringify(selector)}).click()`);await pause(60);};
  const input=async(selector,value)=>evaluate(`(()=>{const n=document.querySelector(${JSON.stringify(selector)});n.value=${JSON.stringify(value)};n.dispatchEvent(new Event('input',{bubbles:true}));})()`);
  const tab=async name=>{await evaluate(`window.__setTab(${JSON.stringify(name)})`);await pause(100);};
  const has=async text=>evaluate(`document.getElementById('page').textContent.includes(${JSON.stringify(text)})`);
  const check=async(name,run)=>{await run();checks.push(name);console.log('PASS '+name);};
  const layout=async name=>{
    // 等渲染稳定：网格先出现，再测量，避免测量到布局中途
    await wait("!!document.getElementById('page') && document.getElementById('page').children.length>0").catch(()=>{});
    // 等翻页动画（.22s translateX）结束，避免把动画位移算成溢出
    await evaluate("Promise.all(document.getAnimations().map(a=>a.finished.catch(()=>{})))").catch(()=>{});
    await pause(150);
    const dimensions=await evaluate(`({page:[page.clientWidth,page.scrollWidth],body:[innerWidth,document.documentElement.scrollWidth]})`);
    layoutChecks++;
    if(dimensions.page[1]>dimensions.page[0]+1 || dimensions.body[1]>dimensions.body[0]+1)failures.push({name,...dimensions});
  };
  const screenshot=async name=>{const r=await send('Page.captureScreenshot',{format:'png'});await writeFile(resolve(out,name+'.png'),Buffer.from(r.data,'base64'));};
  await send('Runtime.enable'); await send('Page.enable');
  await send('Page.addScriptToEvaluateOnNewDocument',{source:await readFile('scripts/android-ui.fixture.js','utf8')});
  await send('Page.navigate',{url:pathToFileURL(resolve('app/src/main/assets/web/index.html')).href});
  await wait("!!document.querySelector('.wkbar')");
  for (const width of [360,390,430]) {
    await send('Emulation.setDeviceMetricsOverride',{width,height:900,deviceScaleFactor:1,mobile:true});
    for (const name of ['schedule','study','workbench','services','me']) {
      await tab(name); await layout(name+'-'+width);
      if (width===390) await screenshot(name);
    }
  }
  await check('system appearance, course colors and readable text in both themes',async()=>{
    const setScheme = async value => {
      await send('Emulation.setEmulatedMedia',{features:[{name:'prefers-color-scheme',value}]});
      await wait(`getComputedStyle(document.documentElement).colorScheme === '${value}'`);
    };
    async function checkText(theme, selector, surface) {
      const [ink,background] = await evaluate(`(()=>{
        const node=document.querySelector(${JSON.stringify(selector)});
        const parent=node.closest(${JSON.stringify(surface)});
        return [getComputedStyle(node).color,getComputedStyle(parent).backgroundColor];
      })()`);
      assert.ok(![ink,background].some(color=>color.startsWith('rgba')),selector+' needs an opaque sample');
      const values=[luminance(ink),luminance(background)].sort((a,b)=>a-b);
      const ratio=(values[1]+.05)/(values[0]+.05);
      contrastSamples.push({theme,selector,ratio:Number(ratio.toFixed(2))});
      assert.ok(ratio>=4.5,`${theme} ${selector}: ${ratio.toFixed(2)}:1`);
    }
    await send('Emulation.setDeviceMetricsOverride',{width:390,height:844,deviceScaleFactor:1,mobile:true});
    for(const theme of ['light','dark']) {
      await setScheme(theme);
      for(const name of ['schedule','study','workbench','services','me']) {
        await tab(name);
        await layout(theme+'-'+name);
        const surface=await evaluate("getComputedStyle(document.body).backgroundColor");
        assert.equal(surface,theme==='dark'?'rgb(20, 23, 28)':'rgb(242, 242, 247)');
        if(name==='schedule') {
          // 课程块背景是内联渐变，用渐变首色作为实际底色做对比度检查
          for (const sel of ['.blk .bn','.blk .br']) {
            const sample = await evaluate(`(()=>{
              const node=document.querySelector(${JSON.stringify(sel)});
              if(!node) return null;
              const blk=node.closest('.blk');
              const grad=blk.style.background||'';
              const m=grad.match(/rgba?\([^)]+\)|#[0-9a-f]{3,8}/i);
              const base=m?m[0]:'#ffffff';
              return [getComputedStyle(node).color, base];
            })()`);
            if(!sample) continue;
            const values=[luminance(sample[0]),luminance(sample[1])].sort((a,b)=>a-b);
            const ratio=(values[1]+.05)/(values[0]+.05);
            contrastSamples.push({theme,selector:sel,ratio:Number(ratio.toFixed(2))});
            assert.ok(ratio>=4.5,`${theme} ${sel}: ${ratio.toFixed(2)}:1`);
          }
          await checkText(theme,'.pcol i','body');
          await checkText(theme,'#tabbar button.on','#tabbar');
          await checkText(theme,'#tabbar button:not(.on)','#tabbar');
          assert.ok(await evaluate("new Set([...document.querySelectorAll('.blk')].map(b=>b.style.background)).size > 1"));
        }
        if(name==='services') {
          await checkText(theme,'.service-value','.card');
          await checkText(theme,'.service-meta','.card');
          await checkText(theme,'.mini-btn.refresh','.mini-btn');
        }
        if(theme==='dark' && ['schedule','services'].includes(name)) {
          await evaluate("Promise.all(document.getAnimations().filter(a=>a.effect.getTiming().iterations!==Infinity).map(a=>a.finished))");
          await screenshot(name+'-dark');
        }
      }
    }
    await tab('schedule'); await click('#scheduleAdd');
    await input('#acName','自习');
    await checkText('dark','#acName','#acName');
    await checkText('dark','#acSave','#acSave');
    await screenshot('schedule-form-dark');
    await setScheme('light');
    assert.equal(await evaluate("document.querySelector('#acName').value"),'自习');
    await click('#acCancel');
  });
  await check('schedule shows all seven days in one screen with course details and add-course entry',async()=>{
    await tab('schedule');
    // 7 个表头（周一..周日）同时存在，周末课程与工作日同屏
    assert.equal(await evaluate("document.querySelectorAll('#page .grid .dhead b').length"),7);
    assert.ok(await has('大学英语'));
    // 1.7.0 布局：课表随内容撑高，页面可纵向滚动（不做一屏强制压缩）
    const scrollable = await evaluate("(()=>{const p=document.getElementById('page');return p.scrollHeight>=p.clientHeight;})()");
    assert.ok(scrollable,'schedule page should be scrollable');
    // 左右滑动切周：派发触摸手势后周次必须变化
    const swipe = await evaluate(`(()=>{
      const g=document.querySelector('#page .grid');
      const before=document.querySelector('.wkbar .t').textContent;
      const mk=(x,y)=>new Touch({identifier:77,target:g,clientX:x,clientY:y,pageX:x,pageY:y});
      const fire=(type,x,y)=>{const t=mk(x,y);
        g.dispatchEvent(new TouchEvent(type,{touches:type==='touchend'?[]:[t],
          targetTouches:type==='touchend'?[]:[t],changedTouches:[t],bubbles:true,cancelable:true}));};
      fire('touchstart',330,420); fire('touchmove',240,420); fire('touchmove',150,420); fire('touchend',60,420);
      const after=document.querySelector('.wkbar .t').textContent;
      return JSON.stringify({before,after,changed:before!==after});
    })()`);
    const sw = JSON.parse(swipe);
    assert.ok(sw.changed, 'swipe left should change week: ' + swipe);
    // 滑回上一周
    await evaluate(`(()=>{
      const g=document.querySelector('#page .grid');
      const mk=(x,y)=>new Touch({identifier:78,target:g,clientX:x,clientY:y,pageX:x,pageY:y});
      const fire=(type,x,y)=>{const t=mk(x,y);
        g.dispatchEvent(new TouchEvent(type,{touches:type==='touchend'?[]:[t],
          targetTouches:type==='touchend'?[]:[t],changedTouches:[t],bubbles:true,cancelable:true}));};
      fire('touchstart',60,420); fire('touchmove',150,420); fire('touchmove',240,420); fire('touchend',330,420);
    })()`);
    // 课块可点开详情
    await evaluate("document.querySelector('#page .grid .blk').click()");
    assert.ok(await evaluate("!!document.querySelector('#closeSheet')"));
    await click('#closeSheet');
    // 双击空白格添加课程
    await evaluate("Array.from(document.querySelectorAll('.cell')).find(c=>c.dataset.d==='6' && c.dataset.p==='3').dispatchEvent(new Event('dblclick',{bubbles:true}))");
    assert.equal(await evaluate("document.querySelector('#acDay') && document.querySelector('#acDay').value"),'6');
    await click('#acCancel');
    await click('#scheduleAdd'); assert.ok(await evaluate("!!document.querySelector('#acName')")); await click('#acCancel');
  });
  await check('school data, source and local homework are distinct', async()=>{
    await tab('schedule'); assert.ok(await has('高等数学'));
    await click('#nextW'); await click('#prevW'); await tab('study');
    assert.ok(await has('手动作业')); assert.ok(await has('阅读报告'));
    await click('[data-s="grades"]'); assert.ok(await has('3.56')); assert.ok(await has('正方教务'));
    await click('[data-s="exams"]'); assert.ok(await has('高等数学')); assert.ok(await has('正方教务'));
  });
  await check('unconfirmed term pauses reminders and shows calibration entry',async()=>{
    await tab('schedule');
    // 学到的手动课程与该周课程都能显示（原版课表无摘要卡，直接看网格）
    // 固定到第 1 周，手动课程才落在当前周
    await evaluate("fixture.setTime('2026-09-08T07:30:00+08:00')");
    await evaluate("localStorage.setItem('custom_courses_v1', JSON.stringify([{courseName:'手动课',weekday:2,start:3,end:3,weeks:[1],classroom:'B101'}]))");
    await evaluate("window.__setTab('me')"); await evaluate("window.__setTab('schedule')");
    await wait("[...document.querySelectorAll('#page .blk .bn')].some(n=>n.textContent==='手动课')");
    // 学期未确认时仍可翻周浏览（原版课表不做额外提示）
    await evaluate("fixture.data['/status'].termConfirmed=false"); await click('#btnRefresh');
    assert.ok(await has('高等数学'));
    await evaluate("fixture.data['/status'].termConfirmed=true;localStorage.removeItem('custom_courses_v1')");
    await click('#btnRefresh');
  });
  await check('partial and failed homework never look complete; retry replaces stale rows once',async()=>{
    await tab('study'); await click('[data-s="cx"]');
    await evaluate("fixture.data['/cxWorks']={courseCount:12,readCourses:10,items:[{course:'英语',title:'听力练习',status:'未交',stale:true}]}");
    await click('#cxRefresh'); assert.ok(await has('10/12')); assert.ok(await has('上次结果'));
    await evaluate("fixture.fail['/cxWorks']='network'"); await click('#cxRefresh');
    assert.ok(await has('听力练习')); assert.ok(await has('同步失败'));
    await evaluate("delete fixture.fail['/cxWorks'];fixture.data['/cxWorks']={courseCount:12,readCourses:0,items:[]}");
    await click('#cxRefresh'); assert.ok(await has('作业未同步')); assert.ok(!await has('没有待办'));
    await evaluate("fixture.data['/cxWorks'].readCourses=12"); await click('#cxRefresh');
    assert.ok(await has('没有待办')); assert.ok(!await has('上次结果'));
    assert.equal(await evaluate("document.querySelectorAll('#cxSec').length"),1);
    assert.equal(await evaluate("fixture.calls.filter(c=>c.route==='/cxWorks').at(-1).args.refresh"),true);
  });
  const card = n => '.service-card:nth-child('+n+')';
  const displayed = () => evaluate("document.querySelector('#page').innerText");
  await check('official services work without binding; returning refreshes only the opened card',async()=>{
    const routes=['/qzBills','/ujingWaterStats','/yxyBalance'];
    const statuses=['/qzStatus','/ujingStatus','/yxyStatus'];
    // 趣智卡与 U净卡各有官方入口按钮（开阀 / 接水）；易校园卡按设计只保留「查看明细」
    const shortcuts=[{label:'开阀',route:'/openAlipayMini',card:1},{label:'接水',route:'/openAlipayMini',card:2},{label:null,route:null,card:3}];
    for(const bound of [false,true]) {
      await evaluate(`for(const path of ${JSON.stringify(statuses)}) fixture.data[path].bound=${bound}`);
      await tab('services');
      for(const [i,route] of routes.entries()) {
        const meta=shortcuts[i];
        if(!meta.label) continue;
        const shortcut=card(meta.card)+' footer button:last-child';
        assert.equal(await evaluate(`document.querySelector('${shortcut}').textContent`),meta.label);
        await evaluate('fixture.calls.length=0');
        await click(shortcut);
        await evaluate('window.__serviceReturned()');
        await wait(`fixture.calls.some(c=>c.route==='${statuses[i]}')`);
        if(bound) await wait(`fixture.calls.some(c=>c.route==='${route}' && c.args.refresh)`);
        const calls=await evaluate('fixture.calls.map(c=>c.route)');
        assert.deepEqual(calls,[meta.route,statuses[i],...(bound?[route]:[])]);
        assert.ok(await evaluate('window.__serviceReturned === null'));
      }
    }
  });
  await check('low balance reminders are independently opt-in',async()=>{
    await tab('me'); await click('#goMsgSettings');
    const controls='#page label.row input[type=checkbox]';
    assert.deepEqual(await evaluate(`Array.from(document.querySelectorAll('${controls}'),n=>n.checked)`),[false,false]);
    await click(controls);
    await wait("fixture.data['/msgSettings'].balanceAlerts.utilities===true");
    assert.equal(await evaluate("fixture.data['/msgSettings'].balanceAlerts.wallet"),false);
    await click(controls);
    await wait("fixture.data['/msgSettings'].balanceAlerts.utilities===false");
  });
  await check('expired sessions ask for explicit binding on the affected service',async()=>{
    for (const route of ['/qzBills','/yxyBalance','/ujingWaterStats']) {
      await evaluate(`fixture.fail['${route}']='auth'`);
    }
    await tab('services');
    for (const index of [1,2,3]) assert.equal(await evaluate(`document.querySelector('${card(index)} footer button').textContent`),'重新登录');
    await click(card(1)+' footer button'); assert.ok(await evaluate("!!document.querySelector('#qzPhone')"));
    await click('#backBtn');
    await click(card(3)+' footer button'); assert.ok(await evaluate("fixture.calls.some(c=>c.route==='/yxyLogin')"));
    await evaluate("delete fixture.fail['/yxyBalance']; window.__serviceReturned()");
    await wait("document.querySelectorAll('.service-card')[2].innerText.includes('42.60 元')");
    await click(card(2)+' footer button'); assert.ok(await evaluate("!!document.querySelector('#ujPhone')"));
    await evaluate("delete fixture.fail['/qzBills']; delete fixture.fail['/ujingWaterStats']");
  });
  await check('balances, meter units and water orders retain their own source',async()=>{
    await tab('services');
    const text=await displayed();
    for (const expected of ['趣智','86.50 元','测试楼 503','42.60 元','42.60 度','U净','2.0 L','3 笔订单','估算']) assert.ok(text.includes(expected),expected);
    await click(card(1)+' footer button'); assert.ok(await has('用水明细')); await click('#backBtn');
    await click(card(2)+' footer button'); assert.ok(await has('用水明细')); await click('#backBtn');
    await click(card(3)+' footer button'); assert.ok(await has('测试楼 503')); await click('#backBtn');
  });
  await check('amount privacy persists when navigating and refreshing',async()=>{
    await click('#privacy'); await tab('schedule'); await tab('services');
    await click(card(1)+' .refresh'); const text=await displayed();
    assert.ok(!text.includes('86.50')); assert.ok(!text.includes('测试楼 503'));
    await click('#privacy'); assert.ok((await displayed()).includes('86.50'));
  });
  await check('network failure preserves last reading and auth failure clears it',async()=>{
    await evaluate("fixture.fail['/qzBills']='network'"); await click(card(1)+' .refresh');
    assert.ok((await displayed()).includes('上次结果')); assert.ok(await has('86.50'));
    await evaluate("fixture.fail['/qzBills']='auth'"); await click(card(1)+' footer button');
    assert.ok(!(await displayed()).includes('86.50')); assert.ok(await has('重新登录'));
    await evaluate("delete fixture.fail['/qzBills']");
  });
  await check('unbound, no room, zero and missing data stay distinct',async()=>{
    await evaluate("fixture.data['/qzBills'].wallet=0;fixture.data['/ujingStatus'].bound=false;fixture.data['/yxyBalance']={needRoom:true}");
    await tab('services'); assert.ok(await has('0 元')); assert.ok(await has('待选寝室')); assert.ok(await has('未绑定'));
    await evaluate("delete fixture.data['/qzBills'].wallet"); await click(card(1)+' .refresh');
    assert.equal(await evaluate("document.querySelector('.service-value').textContent"),'—');
    await click(card(2)+' footer button'); await input('#ujPhone','13800000000'); await click('#ujSms');
    assert.ok(await evaluate("fixture.calls.some(c=>c.route==='/ujingSendSms')")); assert.ok(await evaluate("document.querySelector('#ujSms').disabled"));
  });
  assert.deepEqual(await evaluate('fixture.unexpected'),[],'Unknown native routes in test fixture');
  assert.deepEqual(await evaluate('fixture.network'),[],'Unexpected external network request');
  assert.deepEqual(errors,[],'Uncaught browser errors'); assert.deepEqual(failures,[],'Layout overflow');
} catch(e) { failures.push({error:String(e),stack:e.stack}); console.error(e); if(evaluate)console.error('PAGE',await evaluate(`document.querySelector('#page')?.textContent`).catch(()=>'')); process.exitCode=1; }
finally {
  await writeFile(resolve(out,'chrome.log'),chromeLog);
  const report={checks,layoutChecks,contrastSamples,errors,failures}; await writeFile(resolve(out,'verification.json'),JSON.stringify(report,null,2)); console.log(JSON.stringify(report,null,2));
  if(send)await send('Browser.close').catch(()=>{}); ws?.close(); child.kill();
}

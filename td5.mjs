// 走 saveSettings → loadStatus → drawSchedule 完整链路验证日期
import { resolve } from 'node:path';
import { pathToFileURL } from 'node:url';
import { readFile } from 'node:fs/promises';
import { spawn } from 'node:child_process';

const chrome = process.env.CHROME_PATH;
const port = 9412;
const child = spawn(chrome, ['--headless=new','--no-first-run','--no-default-browser-check',
  `--remote-debugging-port=${port}`,`--user-data-dir=${resolve('build/td4')}/p`,'about:blank'],
  { windowsHide:true, stdio:['ignore','ignore','pipe'] });
const pause=ms=>new Promise(r=>setTimeout(r,ms));
let targets;
for(let i=0;i<120;i++){try{targets=await (await fetch(`http://127.0.0.1:${port}/json`,{signal:AbortSignal.timeout(1000)})).json();if(targets.some(t=>t.type==='page'))break;}catch{}await pause(100);}
const ws=new WebSocket(targets.find(t=>t.type==='page').webSocketDebuggerUrl);
await new Promise(r=>ws.addEventListener('open',r,{once:true}));
let seq=0;const pending=new Map();
ws.addEventListener('message',e=>{const m=JSON.parse(e.data);if(m.id){const p=pending.get(m.id);pending.delete(m.id);m.error?p.reject(m.error):p.resolve(m.result);}});
const send=(method,params={})=>new Promise((res,rej)=>{const id=++seq;pending.set(id,{resolve:res,reject:rej});ws.send(JSON.stringify({id,method,params}));});
const evaluate=async expr=>(await send('Runtime.evaluate',{expression:expr,awaitPromise:true,returnByValue:true})).result?.value;

await send('Runtime.enable'); await send('Page.enable');
await send('Page.addScriptToEvaluateOnNewDocument',{source:await readFile('scripts/android-ui.fixture.js','utf8')});
await send('Emulation.setDeviceMetricsOverride',{width:390,height:844,deviceScaleFactor:1,mobile:true});
await send('Page.navigate',{url:pathToFileURL(resolve('app/src/main/assets/web/index.html')).href});
for(let i=0;i<60;i++){if(await evaluate("!!document.querySelector('#page .grid')"))break;await pause(100);}await pause(600);

// 打开学期设置，填 2027-03-01，保存（走 /saveSettings → fixture 更新 status）
const r = await evaluate(`(async()=>{
  window.__setTab('me');
  return 'me';
})()`);
await pause(300);
const r2 = await evaluate(`(async()=>{
  // 直接调用应用 api 到 /saveSettings，再走 loadStatus 等价流程
  return await new Promise((resolve)=>{
    window.Android.api('/saveSettings', JSON.stringify({termStart:'2027-03-01', termWeeks:18}), 'cbX');
    // fixture 会在 window.__api 回包，但应用没监听 cbX —— 改为直接用应用的 api 包装
    resolve('sent');
  });
})()`);
console.log('saveSettings sent:', r2);
await pause(500);

// 直接用应用 API 再拉一次 status + timetable 并重绘
const r3 = await evaluate(`(async()=>{
  const st = await new Promise((res,rej)=>{
    const id='q'+(++window.__q||1);
    window.__q = window.__q||1;
  });
  return 'skip';
})()`);

// 简单：读当前 fixture status 与屏幕表头
const st = await evaluate(`JSON.stringify(fixture.data['/status'])`);
console.log('fixture status:', st);
const heads = await evaluate(`JSON.stringify([...document.querySelectorAll('#page .grid .dhead i')].map(d=>d.textContent))`);
console.log('headers now:', heads);

ws.close(); child.kill(); process.exit(0);

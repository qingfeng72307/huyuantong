// Local design smoke check. Start a dedicated headless Chrome on port 9337 first.
import {writeFile,mkdir} from 'node:fs/promises';
import {pathToFileURL} from 'node:url';
import {resolve} from 'node:path';
const out=resolve('build/android-design-v1');await mkdir(out,{recursive:true});
const targets=await (await fetch('http://127.0.0.1:9337/json')).json();
const ws=new WebSocket(targets.find(t=>t.type==='page').webSocketDebuggerUrl);
await new Promise(r=>ws.addEventListener('open',r,{once:true}));
let seq=0;const pending=new Map(),errors=[];
ws.addEventListener('message',e=>{const m=JSON.parse(e.data);if(m.id){const p=pending.get(m.id);pending.delete(m.id);m.error?p.reject(m.error):p.resolve(m.result);}if(m.method==='Runtime.exceptionThrown')errors.push(m.params.exceptionDetails.text);});
const send=(method,params={})=>new Promise((resolve,reject)=>{const id=++seq;pending.set(id,{resolve,reject});ws.send(JSON.stringify({id,method,params}));});
const evalJS=async expression=>{const r=await send('Runtime.evaluate',{expression,returnByValue:true,awaitPromise:true});if(r.exceptionDetails)throw Error(JSON.stringify(r.exceptionDetails));return r.result.value;};
const pause=ms=>new Promise(r=>setTimeout(r,ms));
const shot=async name=>{const r=await send('Page.captureScreenshot',{format:'png'});await writeFile(resolve(out,name+'.png'),Buffer.from(r.data,'base64'));};
await send('Runtime.enable');await send('Page.enable');
await send('Emulation.setDeviceMetricsOverride',{width:1440,height:1100,deviceScaleFactor:1,mobile:false});
await send('Page.navigate',{url:pathToFileURL(resolve('design/android-v1/index.html')).href});await pause(700);
await evalJS('document.fonts.ready.then(()=>true)');
if(!await evalJS(`document.fonts.check('500 16px "Campus Sans"','湖院通')`))throw Error('Offline preview font did not load');
const routes=await evalJS('window.DESIGN_SCREENS');if(!routes?.length)throw Error('No screens rendered');
await shot('desktop');
const failures=[];
for(const width of [360,390,430]){
 await send('Emulation.setDeviceMetricsOverride',{width,height:900,deviceScaleFactor:1,mobile:true});
 for(const id of routes){
  await evalJS(`location.hash=${JSON.stringify(id)}`);await pause(30);
  const result=await evalJS(`({title:document.querySelector('#screen .title')?.textContent,overflow:document.documentElement.scrollWidth>innerWidth+1,innerOverflow:document.querySelector('#screen').scrollWidth>document.querySelector('#screen').clientWidth+1,links:[...document.querySelectorAll('#screen a[href^="#"]')].filter(a=>!window.DESIGN_SCREENS.includes(a.hash.slice(1))).map(a=>a.hash)})`);
  if(!result.title||result.overflow||result.innerOverflow||result.links.length)failures.push({width,id,...result});
  if(width===390&&['schedule','study','workbench','services','me','widgets','login'].includes(id))await shot(id);
 }
}
await evalJS(`location.hash='schedule'`);await pause(60);
await evalJS(`document.querySelector('[data-action="next"]').click()`);
if(!await evalJS(`document.querySelector('.weekbar').textContent.includes('13')`))failures.push('Week control');
await evalJS(`document.querySelector('#theme').click()`);await shot('dark');
await evalJS(`document.querySelector('#theme').click();document.querySelector('#overview').click()`);
if(await evalJS(`document.querySelectorAll('.atlasitem').length`)!==routes.length)failures.push('Atlas count');
await send('Emulation.setDeviceMetricsOverride',{width:1440,height:1200,deviceScaleFactor:1,mobile:false});await shot('overview');
await evalJS(`document.querySelector('#overview').click();location.hash='workbench'`);await pause(60);
await evalJS(`(()=>{const s=document.querySelector('#siteSearch');s.value='图书馆';s.dispatchEvent(new Event('input',{bubbles:true}))})()`);
if(await evalJS(`document.querySelectorAll('#sites .row:not([hidden])').length`)!==1)failures.push('Search');
await evalJS(`location.hash='notifications'`);await pause(60);
await evalJS(`document.querySelector('[role=switch]').click()`);
if(await evalJS(`document.querySelector('[role=switch]').getAttribute('aria-checked')`)!=='false')failures.push('Switch');
for(const state of ['loading','empty','offline','expired','error']){
 await evalJS(`(()=>{const s=document.querySelector('#state');s.value=${JSON.stringify(state)};s.dispatchEvent(new Event('change'))})()`);
 if(!await evalJS(`document.querySelector('#screen').textContent.length>10`))failures.push(state);
}
await evalJS(`location.hash='storage'`);await pause(60);await evalJS(`document.querySelector('[data-action=clear]').click()`);
if(!await evalJS(`document.querySelector('dialog').open`))failures.push('Confirmation sheet');
await evalJS(`document.querySelector('#closeSheet').click();location.hash='schedule'`);await pause(60);
await evalJS(`location.hash='services'`);await pause(60);await evalJS(`document.querySelector('[data-action=mask]').click()`);
if(await evalJS(`document.querySelector('#screen').textContent.includes('86.50')`))failures.push('Amount privacy');
await evalJS(`location.hash='widget-edit'`);await pause(60);
if(!await evalJS(`document.querySelector('#screen .widgetpreview').textContent.includes('••••')`))failures.push('Widget default privacy');
await evalJS(`document.querySelector('[aria-label="隐藏金额"]').click()`);
if(!await evalJS(`document.querySelector('#screen .widgetpreview').textContent.includes('86.50')`))failures.push('Widget live preview');
const report={screens:routes.length,widths:[360,390,430],routeViewportChecks:routes.length*3,errors,failures,screenshots:out};
await writeFile(resolve(out,'verification.json'),JSON.stringify(report,null,2));console.log(JSON.stringify(report,null,2));
await send('Browser.close');ws.close();if(failures.length||errors.length)process.exitCode=1;

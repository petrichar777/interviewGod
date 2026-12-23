/** 欢迎引导弹窗 UI-11 测量（新会话首次登录出现）。 */
import { spawn } from 'node:child_process'
import { mkdtempSync, writeFileSync } from 'node:fs'
import { tmpdir } from 'node:os'
import { join } from 'node:path'
const PORT = 5173, CDP = 9359
const CHROME = process.env.UX_CHROME || 'C:/Program Files/Google/Chrome/Application/chrome.exe'
const PW = process.env.UX_TEST_PASSWORD || ''
const sleep = (ms) => new Promise((r) => setTimeout(r, ms))
const profile = mkdtempSync(join(tmpdir(), 'uixacc-w-'))
const proc = spawn(CHROME, ['--headless=new','--disable-gpu','--no-sandbox',`--remote-debugging-port=${CDP}`,`--user-data-dir=${profile}`,'--no-first-run','--hide-scrollbars','--window-size=1440,900','about:blank'],{stdio:'ignore'})
const wsUrl = await (async () => { for (let i=0;i<80;i++){ try{const r=await fetch(`http://127.0.0.1:${CDP}/json/version`); if(r.ok) return (await r.json()).webSocketDebuggerUrl }catch{} await sleep(250) } throw new Error('cdp') })()
const ws = new WebSocket(wsUrl); await new Promise((res,rej)=>{ws.addEventListener('open',res);ws.addEventListener('error',rej)})
let id=0; const pending=new Map(); let sid
ws.addEventListener('message',(ev)=>{ const m=JSON.parse(ev.data); if(m.id&&pending.has(m.id)){const p=pending.get(m.id);pending.delete(m.id);m.error?p.reject(new Error(m.error.message)):p.resolve(m.result)} })
const send=(method,params={},s)=>new Promise((resolve,reject)=>{const i=++id;pending.set(i,{resolve,reject});ws.send(JSON.stringify({id:i,method,params,sessionId:s||sid}))})
const {targetId}=await send('Target.createTarget',{url:'about:blank'},undefined)
const att=await send('Target.attachToTarget',{targetId,flatten:true},undefined); sid=att.sessionId
await send('Page.enable'); await send('Runtime.enable')
await send('Emulation.setDeviceMetricsOverride',{width:390,height:844,deviceScaleFactor:1,mobile:true})
await send('Page.navigate',{url:`http://localhost:${PORT}/login`}); await sleep(1500)
const ev=async(expression)=>{const r=await send('Runtime.evaluate',{expression,returnByValue:true,awaitPromise:true}); return r.result?.value}
await ev(`(()=>{const set=(sel,v)=>{const el=document.querySelector(sel);Object.getOwnPropertyDescriptor(HTMLInputElement.prototype,'value').set.call(el,v);el.dispatchEvent(new Event('input',{bubbles:true}))};set('input[placeholder="输入您的用户名"]','uixacc_other');set('input[placeholder="输入密码"]',${JSON.stringify(PW)});document.querySelector('button[type="submit"]').click()})()`)
for(let i=0;i<60;i++){ if(await ev(`location.pathname.startsWith('/app/')&&document.body.innerText.includes('欢迎来到面试达人')`)) break; await sleep(200) }
await sleep(500)
const res = await ev(`(()=>{
  const modal=Array.from(document.querySelectorAll('div')).find((d)=>d.innerText&&d.innerText.includes('欢迎来到面试达人')&&d.querySelectorAll('button,a').length<=4)||document.body
  const items=Array.from(document.querySelectorAll('button,a,[role="button"]')).filter((el)=>{const t=(el.textContent||'').trim(); return t.includes('开始刷题')||t.includes('开始面试')||t.includes('以后再说')})
  const rect=(el)=>{const r=el.getBoundingClientRect();return {text:(el.textContent||'').trim().slice(0,16),w:Math.round(r.width),h:Math.round(r.height)}}
  const cs=(el)=>{const s=getComputedStyle(el);return {color:s.color,fontSize:s.fontSize,fontWeight:s.fontWeight}}
  return {modalVisible:document.body.innerText.includes('欢迎来到面试达人'),items:items.map((el)=>({...rect(el),...cs(el)}))}
})()`)
writeFileSync(join(process.cwd(),'evidence','welcome-modal.json'),JSON.stringify({viewport:'390x844',mode:'Chrome 视口模拟（非真机）',...res},null,2))
console.log(JSON.stringify(res))
ws.close(); proc.kill()

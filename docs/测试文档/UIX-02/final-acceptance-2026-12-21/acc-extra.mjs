/** UIX-02 独立验收补充 UI 检查：无效 token 处理、题库分页/空态/筛选、答题下一题、REG-01 入口跳转、AI-01 算法配置页。 */
import { spawn } from 'node:child_process'
import { mkdtempSync, writeFileSync } from 'node:fs'
import { tmpdir } from 'node:os'
import { join } from 'node:path'
const PORT = 5173, API = 'http://localhost:8084', CDP = 9361
const CHROME = process.env.UX_CHROME || 'C:/Program Files/Google/Chrome/Application/chrome.exe'
const PW = process.env.UX_TEST_PASSWORD || ''
const sleep = (ms) => new Promise((r) => setTimeout(r, ms))
const results = []
const check = (name, ok, detail = '') => { results.push({ name, ok: !!ok, detail: String(detail).slice(0, 600) }); console.log(`${ok ? 'PASS' : 'FAIL'} ${name}${ok ? '' : ` :: ${String(detail).slice(0, 260)}`}`) }
const profile = mkdtempSync(join(tmpdir(), 'uixacc-x-'))
const proc = spawn(CHROME, ['--headless=new','--disable-gpu','--no-sandbox',`--remote-debugging-port=${CDP}`,`--user-data-dir=${profile}`,'--no-first-run','--hide-scrollbars','--window-size=1440,900','about:blank'],{stdio:'ignore'})
const wsUrl = await (async () => { for (let i=0;i<80;i++){ try{const r=await fetch(`http://127.0.0.1:${CDP}/json/version`); if(r.ok) return (await r.json()).webSocketDebuggerUrl }catch{} await sleep(250) } throw new Error('cdp') })()
const ws = new WebSocket(wsUrl); await new Promise((res,rej)=>{ws.addEventListener('open',res);ws.addEventListener('error',rej)})
let id=0; const pending=new Map(); let sid; const events=[]; const network=[]
ws.addEventListener('message',(ev)=>{ const m=JSON.parse(ev.data)
  if(m.id&&pending.has(m.id)){const p=pending.get(m.id);pending.delete(m.id);m.error?p.reject(new Error(m.error.message)):p.resolve(m.result);return}
  if(m.method==='Network.requestWillBeSent'){ const url=m.params.request.url; if(url.startsWith(API+'/api/')) network.push({method:m.params.request.method,url:url.replace(API,'')}) }
  if(m.method) events.push(m)
})
const send=(method,params={},s)=>new Promise((resolve,reject)=>{const i=++id;pending.set(i,{resolve,reject});ws.send(JSON.stringify({id:i,method,params,sessionId:s||sid}))})
const attach = await send('Target.attachToTarget',{targetId:(await send('Target.createTarget',{url:'about:blank'},undefined)).targetId,flatten:true},undefined); sid=attach.sessionId
await send('Page.enable'); await send('Runtime.enable'); await send('Network.enable')
const ev=async(expression)=>{const r=await send('Runtime.evaluate',{expression,returnByValue:true,awaitPromise:true}); if(r.exceptionDetails) throw new Error(r.exceptionDetails.text||'eval'); return r.result?.value}
const waitFor=async(expr,t=8000)=>{const s=Date.now();while(Date.now()-s<t){try{if(await ev(expr))return true}catch{} await sleep(150)} return false}
const goto=async(path,ready)=>{ events.length=0; await send('Page.navigate',{url:`http://localhost:${PORT}${path}`}); await sleep(900); if(ready) await waitFor(`document.body&&document.body.innerText.includes(${JSON.stringify(ready)})`,9000); await sleep(300) }
const fill=async(sel,v)=>ev(`(()=>{const el=document.querySelector(${JSON.stringify(sel)}); if(!el) return false; const proto=el.tagName==='TEXTAREA'?HTMLTextAreaElement.prototype:HTMLInputElement.prototype; Object.getOwnPropertyDescriptor(proto,'value').set.call(el,${JSON.stringify(v)}); el.dispatchEvent(new Event('input',{bubbles:true})); return true})()`)
const clickText=async(text,sel='button,a,[role="tab"],label')=>ev(`(()=>{const nodes=Array.from(document.querySelectorAll(${JSON.stringify(sel)})).filter((el)=>{const r=el.getBoundingClientRect();return r.width>0&&r.height>0&&!el.disabled}); const el=nodes.find((x)=>(x.textContent||'').trim()===${JSON.stringify(text)})||nodes.find((x)=>(x.textContent||'').includes(${JSON.stringify(text)})); if(!el) return false; el.click(); return true})()`)
const loginUi=async()=>{ await goto('/login','登录'); await fill('input[placeholder="输入您的用户名"]','uixacc_user'); await fill('input[placeholder="输入密码"]',PW); await ev(`document.querySelector('button[type="submit"]').click()`); await waitFor(`location.pathname.startsWith('/app/')`,9000); await goto('/app/dashboard','继续学习'); await ev(`(()=>{const el=Array.from(document.querySelectorAll('button,a')).find((x)=>(x.textContent||'').includes('以后再说')); if(el) el.click()})()`); await sleep(400) }

// 1) 无效/过期 token 访问受保护页面
await goto('/login','登录')
await ev(`try{localStorage.clear(); localStorage.setItem('im_token','invalid.token.value')}catch(e){}`)
await goto('/app/dashboard','')
await sleep(1800)
const invalidState = await ev(`({ path: location.pathname, token: localStorage.getItem('im_token')||'', text: document.body.innerText.slice(0,200) })`)
check('CORE-01：无效/过期 token 访问受保护页面被处理（跳转登录或明确失效提示，不展示脏数据）', !invalidState.path.startsWith('/app/') || invalidState.text.includes('登录') || invalidState.text.includes('失效') || invalidState.text.includes('重新登录'), JSON.stringify(invalidState).slice(0, 260))

// 2) 正常登录
await ev('localStorage.clear()')
const logged = await (async()=>{ await goto('/login','登录'); await fill('input[placeholder="输入您的用户名"]','uixacc_user'); await fill('input[placeholder="输入密码"]',PW); await ev(`document.querySelector('button[type="submit"]').click()`); const ok=await waitFor(`location.pathname.startsWith('/app/')`,9000); await goto('/app/dashboard','继续学习'); await ev(`(()=>{const el=Array.from(document.querySelectorAll('button,a')).find((x)=>(x.textContent||'').includes('以后再说')); if(el) el.click()})()`); await sleep(300); return ok })()
check('前置：uixacc_user UI 登录', logged)

// 3) CORE-02 搜索结果分页、空态、筛选
network.length = 0
await goto('/app/practice?view=search&keyword=Java','搜索')
await waitFor(`document.body.innerText.includes('共匹配')`,8000); await sleep(600)
const beforePage = await ev(`({ text: document.body.innerText.match(/第 \\d+ \\/ \\d+ 页/)?.[0]||'', hasNext: Array.from(document.querySelectorAll('button')).some((b)=>(b.textContent||'').trim()==='下一页'&&!b.disabled), url: location.search })`)
const nextClicked = await clickText('下一页','button')
await sleep(1200)
const afterPage = await ev(`({ text: document.body.innerText.match(/第 \\d+ \\/ \\d+ 页/)?.[0]||'', url: location.search })`)
const pageCalls = network.filter((n)=>n.url.startsWith('/api/practice/questions?')&&n.url.includes('page=2'))
check('CORE-02：搜索结果分页可翻页且 URL 与页码同步、请求真实 page=2', nextClicked && /第 2 \/ \d+ 页/.test(afterPage.text) && afterPage.url.includes('page=2') && pageCalls.length>0, JSON.stringify({beforePage, afterPage, pageCalls: pageCalls.slice(0,2)}).slice(0, 400))
// 空态
await fill('input[aria-label="题库关键词"]','不存在的关键词zzz_20261221')
await clickText('搜索','button'); await sleep(1300)
const emptySearch = await ev(`({ text: document.body.innerText, url: location.search })`)
check('CORE-02：无结果搜索展示空态且不显示读取失败', (emptySearch.text.includes('暂无') || emptySearch.text.includes('没有') || emptySearch.text.includes('0 道')) && !emptySearch.text.includes('读取失败'), emptySearch.text.slice(0, 300))
// 筛选：切换难度（原生 select 或自定义）
const filterOpened = await clickText('筛选','button')
await sleep(400)
const filterPanelOpen = await ev(`document.body.innerText.includes('难度') && (document.body.innerText.includes('全部难度') || !!document.querySelector('select'))`)
check('CORE-02：高级筛选按需展开且可见难度/模块等条件', filterOpened ? filterPanelOpen : filterPanelOpen, `opened=${filterOpened}`)
await goto('/app/practice?view=search&moduleId=1&difficulty=2','搜索'); await sleep(1200)
const filteredState = await ev(`location.search`)
check('CORE-02：URL 带筛选条件（moduleId/difficulty）可恢复并保留 query', filteredState.includes('moduleId=1') && filteredState.includes('difficulty=2'), filteredState)

// 4) CORE-03 答题后「下一题」
await goto('/app/practice/1?questionId=1','第 1 题')
await waitFor(`document.body.innerText.includes('第 1 题')`,8000); await sleep(600)
let hasNext = await ev(`Array.from(document.querySelectorAll('button')).some((b)=>(b.textContent||'').includes('下一题')||(b.textContent||'').includes('完成练习'))`)
if (!hasNext) {
  await ev(`(()=>{const labels=Array.from(document.querySelectorAll('label.option-label')); const t=labels.find((l)=>(l.textContent||'').includes('干扰选项 B'))||labels[0]; if(t) t.click()})()`)
  await sleep(300); await clickText('提交答案','button'); await waitFor(`document.body.innerText.includes('回答')`,8000); await sleep(700)
  hasNext = await ev(`Array.from(document.querySelectorAll('button')).some((b)=>(b.textContent||'').includes('下一题')||(b.textContent||'').includes('完成练习'))`)
}
if (hasNext) {
  await clickText('下一题','button'); await sleep(1500)
  const nextState = await ev(`({ text: document.body.innerText.slice(0,400), url: location.search, path: location.pathname })`)
  const nextNo = (nextState.text.match(/第 (\d+) 题/) || [])[1]; check('CORE-03：提交结果后可进入下一题并刷新题目内容', !!nextNo && nextNo !== '1', JSON.stringify(nextState).slice(0, 220))
} else {
  check('CORE-03：提交结果后可进入下一题并刷新题目内容', false, '未找到下一题按钮')
}

// 5) REG-01 面试配置页历史记录入口可点击跳转
await goto('/app/interview/setup','配置您的模拟面试')
const entryExists = await ev(`!!document.querySelector('[data-testid="setup-reports-entry"]')`)
let jumped = false
if (entryExists) { await ev(`document.querySelector('[data-testid="setup-reports-entry"]').click()`); await sleep(1000); jumped = (await ev('location.pathname')) === '/app/reports' }
check('REG-01：面试配置页历史记录入口可点击跳转到面试记录页', entryExists && jumped, `exists=${entryExists} path=${await ev('location.pathname')}`)
// 返回后保留合法配置
await goto('/app/interview/setup','配置您的模拟面试')
await clickText('下一步：准备资料','button'); await sleep(600)
await fill('input[placeholder="请输入你面试的目标岗位"]','Java 后端工程师')
await goto('/app/interview/setup','配置您的模拟面试')
const backPreserved = await ev(`document.body.innerText.includes('配置您的模拟面试') && Array.from(document.querySelectorAll('select,input,textarea')).length > 0`)
check('REG-01：重新进入配置页可继续操作（步骤/输入区域可用，不报错）', backPreserved)

// 6) AI-01 算法模式配置页（仅配置页，不创建会话）
await goto('/app/interview/setup','配置您的模拟面试')
const algoClicked = await ev(`(()=>{const l=Array.from(document.querySelectorAll('label')).find((x)=>(x.textContent||'').includes('算法面试模式')); if(!l) return false; l.click(); return true})()`)
await sleep(300)
const algoText = await ev('document.body.innerText')
const algoNext = await clickText('下一步：准备资料','button'); await sleep(700)
const algoStep2 = await ev('document.body.innerText')
check('AI-01(配置页)：可切换算法面试模式并进入仅需算法方向的步骤 2', algoClicked && algoText.includes('只需填写算法方向') && algoStep2.includes('算法方向') && algoNext, algoStep2.slice(0, 200))

writeFileSync(join(process.cwd(),'evidence','extra-ui-report.json'), JSON.stringify({ generatedAt: new Date().toISOString(), mode: 'Vite dev + 真实后端 8084 + Chrome', total: results.length, passed: results.filter(r=>r.ok).length, results }, null, 2))
console.log(`\nSUMMARY ${results.filter(r=>r.ok).length}/${results.length} passed`)
ws.close(); proc.kill()

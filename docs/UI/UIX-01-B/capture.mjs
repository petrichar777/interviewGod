/**
 * UIX-01-B 原型截图脚本（只读原型，不修改 Front 业务源码）。
 * 用法：node docs/UI/UIX-01-B/capture.mjs
 * 依赖：本机 Chrome（无头模式）。可用环境变量 CHROME 指定可执行文件路径。
 */
import { execFileSync } from 'node:child_process'
import { existsSync, mkdirSync } from 'node:fs'
import { dirname, join } from 'node:path'
import { fileURLToPath, pathToFileURL } from 'node:url'

const here = dirname(fileURLToPath(import.meta.url))
const outDir = join(here, 'screenshots')
if (!existsSync(outDir)) mkdirSync(outDir, { recursive: true })

const chrome = process.env.CHROME || 'C:/Program Files/Google/Chrome/Application/chrome.exe'
if (!existsSync(chrome)) {
  console.error('未找到 Chrome，请设置 CHROME 环境变量')
  process.exit(1)
}

const shots = [
  // 面试配置 B01（桌面）
  ['01-setup-step1-1440', 'setup', 'step1', 1440, 1240],
  ['02-setup-step2-comp-1440', 'setup', 'step2-comp', 1440, 1360],
  ['03-setup-step3-1440', 'setup', 'step3', 1440, 1180],
  ['04-setup-step2-algo-1440', 'setup', 'step2-algo', 1440, 1020],
  ['05-setup-step2-errors-1440', 'setup', 'step2-errors', 1440, 1360],
  ['06-setup-quota-empty-1440', 'setup', 'quota-empty', 1440, 1180],
  // 预检 B02（桌面）
  ['07-precheck-ready-1440', 'precheck', 'ready', 1440, 1260],
  ['08-precheck-pending-1440', 'precheck', 'pending', 1440, 920],
  ['09-precheck-degraded-1440', 'precheck', 'degraded', 1440, 1080],
  // 对话 B02（桌面）
  ['10-chat-qa-1440', 'chat', 'qa', 1440, 900],
  ['11-chat-training-1440', 'chat', 'training', 1440, 900],
  ['12-chat-reverse-qa-1440', 'chat', 'reverse-qa', 1440, 900],
  ['13-chat-ended-pending-1440', 'chat', 'ended-pending', 1440, 900],
  ['14-chat-aux-1440', 'chat', 'aux', 1440, 900],
  ['15-chat-end-confirm-1440', 'chat', 'end-confirm', 1440, 900],
  // 记录列表 B03（桌面）
  ['16-reports-list-1440', 'reports', 'list', 1440, 1500],
  ['17-reports-empty-1440', 'reports', 'empty', 1440, 900],
  ['18-reports-error-1440', 'reports', 'error', 1440, 900],
  // 单场报告 B03（桌面）
  ['19-report-overview-1440', 'report-detail', 'overview', 1440, 1300],
  ['20-report-ability-1440', 'report-detail', 'ability', 1440, 1180],
  ['21-report-replay-1440', 'report-detail', 'evidence-jump', 1440, 1420],
  ['22-report-plan-1440', 'report-detail', 'plan', 1440, 1820],
  ['23-report-degraded-1440', 'report-detail', 'degraded', 1440, 1250],
  ['24-report-unevaluated-1440', 'report-detail', 'unevaluated', 1440, 780],
  // 简历优化 B04（桌面）
  ['25-resume-prepare-1440', 'resume', 'prepare', 1440, 1220],
  ['26-resume-analyzing-1440', 'resume', 'analyzing', 1440, 820],
  ['27-resume-overview-1440', 'resume', 'overview', 1440, 1450],
  ['28-resume-jd-1440', 'resume', 'jd', 1440, 1200],
  ['29-resume-optimize-1440', 'resume', 'optimize', 1440, 1250],
  ['30-resume-merged-1440', 'resume', 'optimize-merged', 1440, 1350],
  ['31-resume-history-1440', 'resume', 'history', 1440, 980],
  ['32-resume-parse-fail-1440', 'resume', 'prepare-parse-fail', 1440, 1220],
  // 移动端 390
  ['33-setup-step1-390', 'setup', 'step1', 390, 1560],
  ['34-setup-step2-comp-390', 'setup', 'step2-comp', 390, 1820],
  ['35-setup-step3-390', 'setup', 'step3', 390, 1380],
  ['36-precheck-ready-390', 'precheck', 'ready', 390, 1560],
  ['37-chat-qa-390', 'chat', 'qa', 390, 844],
  ['38-chat-training-390', 'chat', 'training', 390, 844],
  ['39-reports-list-390', 'reports', 'list', 390, 1650],
  ['40-report-overview-390', 'report-detail', 'overview', 390, 1780],
  ['41-report-plan-390', 'report-detail', 'plan', 390, 1900],
  ['42-resume-prepare-390', 'resume', 'prepare', 390, 1900],
  ['43-resume-optimize-390', 'resume', 'optimize', 390, 1900],
  ['44-resume-history-390', 'resume', 'history', 390, 844],
  // 平板 768
  ['45-setup-step1-768', 'setup', 'step1', 768, 1240],
  ['46-report-overview-768', 'report-detail', 'overview', 768, 1500]
]

const layer = process.argv[2] // 可选：只截某前缀，例如 3
for (const [name, page, state, width, height] of shots) {
  if (layer && !name.startsWith(layer)) continue
  const out = join(outDir, `${name}.png`)
  let url
  let winW = width
  let winH = height
  if (width < 500) {
    // Chrome 无头在 Windows 有最小窗口宽度（约 500px），窄视口用 iframe 容器还原真实 390/320 CSS 宽度
    const wrapper = join(here, 'screens', 'device.html')
    const label = encodeURIComponent(`${page} · ${state} · ${width}px`)
    url = `${pathToFileURL(wrapper).href}?page=${page}&state=${encodeURIComponent(state)}&w=${width}&h=${height}&label=${label}`
    winW = 500
    winH = height + 84
  } else {
    const file = join(here, 'pages', `${page}.html`)
    url = `${pathToFileURL(file).href}?state=${encodeURIComponent(state)}&demo=0`
  }
  execFileSync(
    chrome,
    [
      '--headless=new',
      '--disable-gpu',
      '--hide-scrollbars',
      '--no-sandbox',
      '--force-device-scale-factor=1',
      '--virtual-time-budget=2500',
      `--window-size=${winW},${winH}`,
      `--screenshot=${out}`,
      url
    ],
    { stdio: 'ignore' }
  )
  console.log('captured', name)
}
console.log('done')

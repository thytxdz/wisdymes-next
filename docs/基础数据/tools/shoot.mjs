// 操作手册截图：启动无界面 Chrome，登录本机系统，按配置逐页打开、执行点击，截图存成 PNG。
// 用法：node shoot.mjs <配置.json> <输出目录>
// 配置：{ "base": "http://localhost:5173", "user": "...", "password": "...", "shots": [
//   { "name": "xxx", "path": "/masterdata/shifts", "wait": 1500, "actions": ["js 表达式", ...],
//     "clip": "css 选择器（可选，只截这个元素）", "height": 900 } ] }
import { spawn } from 'node:child_process'
import { mkdirSync, readFileSync, writeFileSync, rmSync } from 'node:fs'
import { join } from 'node:path'
import { tmpdir } from 'node:os'

const [configPath, outDir] = process.argv.slice(2)
const config = JSON.parse(readFileSync(configPath, 'utf8'))
mkdirSync(outDir, { recursive: true })
const PORT = 9333
const profile = join(tmpdir(), `shoot-${Date.now()}`)
const chrome = spawn('/Applications/Google Chrome.app/Contents/MacOS/Google Chrome', [
  '--headless=new', `--remote-debugging-port=${PORT}`, `--user-data-dir=${profile}`,
  '--no-first-run', '--no-default-browser-check', '--hide-scrollbars', '--lang=zh-CN', 'about:blank',
], { stdio: 'ignore' })

const sleep = (ms) => new Promise((r) => setTimeout(r, ms))

async function target() {
  for (let i = 0; i < 50; i++) {
    try {
      const list = await (await fetch(`http://127.0.0.1:${PORT}/json`)).json()
      const page = list.find((t) => t.type === 'page')
      if (page) return page.webSocketDebuggerUrl
    } catch {}
    await sleep(200)
  }
  throw new Error('Chrome 没有启动')
}

const ws = new WebSocket(await target())
await new Promise((r) => ws.addEventListener('open', r, { once: true }))
let seq = 0
const pending = new Map()
ws.addEventListener('message', (e) => {
  const msg = JSON.parse(e.data)
  if (msg.id && pending.has(msg.id)) {
    const { resolve, reject } = pending.get(msg.id)
    pending.delete(msg.id)
    msg.error ? reject(new Error(JSON.stringify(msg.error))) : resolve(msg.result)
  }
})
const send = (method, params = {}) =>
  new Promise((resolve, reject) => {
    const id = ++seq
    pending.set(id, { resolve, reject })
    ws.send(JSON.stringify({ id, method, params }))
  })
async function evaluate(expression) {
  const r = await send('Runtime.evaluate', { expression: `(async () => { ${expression} })()`, awaitPromise: true, returnByValue: true })
  if (r.exceptionDetails) throw new Error(`${expression}\n${r.exceptionDetails.exception?.description ?? r.exceptionDetails.text}`)
  return r.result.value
}
async function viewport(height = 900) {
  await send('Emulation.setDeviceMetricsOverride', { width: 1440, height, deviceScaleFactor: 2, mobile: false })
}
async function go(url, wait = 1500) {
  await send('Page.navigate', { url })
  await sleep(wait)
}

try {
  await send('Page.enable')
  await send('Runtime.enable')
  await viewport()
  // 登录
  await go(`${config.base}/login`, 2500)
  await evaluate(`
    const set = (el, v) => { el.value = v; el.dispatchEvent(new Event('input', { bubbles: true })) }
    const inputs = document.querySelectorAll('input')
    set(inputs[0], ${JSON.stringify(config.user)}); set(inputs[1], ${JSON.stringify(config.password)})
    document.querySelector('button[type=submit], .el-button--primary').click()`)
  await sleep(3000)

  for (const shot of config.shots) {
   try {
    await viewport(shot.height ?? 900)
    await go(`${config.base}${shot.path}`, shot.wait ?? 2000)
    for (const action of shot.actions ?? []) {
      await evaluate(action)
      await sleep(shot.actionWait ?? 900)
    }
    let clip
    if (shot.clip) {
      const rect = await evaluate(`const el = [...document.querySelectorAll(${JSON.stringify(shot.clip)})].find((e) => e.offsetParent !== null) ?? document.querySelector(${JSON.stringify(shot.clip)}); const r = el.getBoundingClientRect(); return { x: r.x, y: r.y, width: r.width, height: r.height }`)
      clip = { ...rect, scale: 1 }
    }
    const { data } = await send('Page.captureScreenshot', { format: 'png', ...(clip ? { clip } : {}), captureBeyondViewport: false })
    writeFileSync(join(outDir, `${shot.name}.png`), Buffer.from(data, 'base64'))
    console.log('ok', shot.name)
   } catch (error) {
    console.error('FAILED', shot.name, error.message.split('\n').slice(-3).join(' | '))
    process.exitCode = 1
   }
  }
} catch (error) {
  console.error('FAILED', error.message)
  process.exitCode = 1
} finally {
  ws.close()
  chrome.kill()
  await sleep(500)
  rmSync(profile, { recursive: true, force: true })
}

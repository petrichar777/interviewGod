import { defineConfig, type Plugin } from 'vite'
import vue from '@vitejs/plugin-vue'
import { fileURLToPath, URL } from 'node:url'

/**
 * 产出 `/version.json`（U-01）。
 *
 * 构建时写入一个基于时间戳的版本号，dev 下用中间件直出，
 * 供 `useVersionCheck` 轮询比对；没有这个文件，更新横幅永远不可达。
 */
function emitVersionJson(): Plugin {
  const version = Date.now().toString(36)
  const payload = JSON.stringify({ version })
  return {
    name: 'emit-version-json',
    generateBundle() {
      this.emitFile({ type: 'asset', fileName: 'version.json', source: payload })
    },
    configureServer(server) {
      server.middlewares.use('/version.json', (_req, res) => {
        res.setHeader('Content-Type', 'application/json')
        res.setHeader('Cache-Control', 'no-store')
        res.end(payload)
      })
    },
  }
}

export default defineConfig({
  plugins: [vue(), emitVersionJson()],
  resolve: {
    alias: {
      '@': fileURLToPath(new URL('./src', import.meta.url)),
    },
  },
})

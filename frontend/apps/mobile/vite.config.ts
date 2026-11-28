import { fileURLToPath, URL } from 'node:url'
import vue from '@vitejs/plugin-vue'
import { defineConfig } from 'vitest/config'

// 移动端（PDA、手机、平板，2026-11-26）：和管理端调用同一套接口。
// 开发时：pnpm --filter mobile dev，打开 http://localhost:5175 ；PDA 上用 http://<电脑的局域网地址>:5175 。
export default defineConfig({
  plugins: [vue()],
  resolve: {
    alias: {
      '@': fileURLToPath(new URL('./src', import.meta.url)),
      // 只借用管理端由后端生成的接口类型（schema.d.ts），不借用页面
      '@admin-api': fileURLToPath(new URL('../admin/src/api', import.meta.url)),
    },
  },
  server: {
    port: 5175,
    host: true,
    proxy: { '/api': 'http://localhost:8090' },
  },
  test: {
    environment: 'happy-dom',
  },
})

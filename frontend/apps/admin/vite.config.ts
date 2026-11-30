import { fileURLToPath, URL } from 'node:url'
import vue from '@vitejs/plugin-vue'
import { defineConfig } from 'vitest/config'

export default defineConfig({
  plugins: [vue()],
  resolve: {
    alias: { '@': fileURLToPath(new URL('./src', import.meta.url)) },
  },
  server: {
    port: 5173,
    // 开发时把接口请求转给本机的 mes-server（工位终端也在 mes-server，2026-11-26）
    // 本机 8080 被别的程序占用时，用 MES_API 指定 mes-server 地址，例如 MES_API=http://localhost:8090 pnpm dev
    proxy: { '/api': process.env.MES_API ?? 'http://localhost:8080' },
  },
  test: {
    environment: 'happy-dom',
  },
})

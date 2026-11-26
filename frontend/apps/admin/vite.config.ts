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
    // 开发时把接口请求转给本机的 mes-server；工位终端的 /eip 转给 eip（bin/dev-eip）
    proxy: { '/api': 'http://localhost:8080', '/eip': 'http://localhost:8095' },
  },
  test: {
    environment: 'happy-dom',
  },
})

// 临时预览配置（浏览器验证用，用完删除）：后端在 8092
import base from './vite.config'
export default { ...base, server: { port: 5174, proxy: { '/api': 'http://localhost:8092', '/eip': 'http://localhost:8095' } } }

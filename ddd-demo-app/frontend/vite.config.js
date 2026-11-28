import { defineConfig } from 'vite'
import vue from '@vitejs/plugin-vue'

// 构建产物直接输出到 Spring Boot 的 static 目录，访问 http://localhost:8091/ 即可
export default defineConfig({
  plugins: [vue()],
  base: './',
  build: {
    outDir: '../src/main/resources/static',
    emptyOutDir: true
  },
  server: {
    port: 5173,
    proxy: {
      // 开发态把接口代理到本地后端，避免跨域
      '/api': {
        target: 'http://127.0.0.1:8091',
        changeOrigin: true
      }
    }
  }
})

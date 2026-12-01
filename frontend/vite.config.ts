import react from '@vitejs/plugin-react'
import { defineConfig } from 'vite'

// Dev: chạy ở cổng 5173, chuyển /api và /uploads sang backend 8080.
// Build: xuất thẳng vào resources/static của backend, mở http://localhost:8080 là dùng được.
const backend = process.env.BACKEND_URL ?? 'http://localhost:8080'

export default defineConfig({
  plugins: [react()],
  server: { port: 5173, proxy: { '/api': backend, '/uploads': backend } },
  build: { outDir: '../backend/src/main/resources/static', emptyOutDir: true },
})

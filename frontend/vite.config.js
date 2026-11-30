import { defineConfig } from 'vite'
import vue from '@vitejs/plugin-vue'

const target = process.env.API_TARGET || 'http://localhost:8080'

export default defineConfig({
  plugins: [vue()],
  server: {
    port: 5173,
    host: true,
    proxy: {
      '/api': { target, changeOrigin: true },
      '/ws': { target: target.replace('http', 'ws'), ws: true }
    }
  },
  build: {
    chunkSizeWarningLimit: 2000
  }
})

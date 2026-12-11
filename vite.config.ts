import { fileURLToPath, URL } from 'node:url'
import { defineConfig } from 'vite'
import react from '@vitejs/plugin-react'

export default defineConfig({
  plugins: [react()],
  resolve: {
    alias: {
      '@': fileURLToPath(new URL('./src', import.meta.url)),
    },
  },
  server: {
    port: 5175,
    strictPort: true,
    proxy: {
      '/main-api/': {
        target: 'http://127.0.0.1:8082',
        rewrite: (path) => path.replace(/^\/main-api(?=\/)/, '/api'),
      },
    },
  },
})
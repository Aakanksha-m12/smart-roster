import react from '@vitejs/plugin-react'
import { defineConfig } from 'vite'

// The SPA is served by Spring Boot in production. In development Vite proxies /api
// to the backend so the session and CSRF cookies stay on one origin.
export default defineConfig({
  plugins: [react()],
  server: {
    port: 5173,
    proxy: {
      '/api': {
        target: 'http://localhost:8080',
        changeOrigin: false,
      },
    },
  },
})

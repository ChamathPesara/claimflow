import { defineConfig } from 'vite'
import react from '@vitejs/plugin-react'

// /api goes to the Spring Boot backend, so the browser sees one address
export default defineConfig({
  plugins: [react()],
  server: { proxy: { '/api': 'http://localhost:18080' } },
})

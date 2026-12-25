import { fileURLToPath } from 'node:url'
import tailwindcss from '@tailwindcss/vite'
import react from '@vitejs/plugin-react'
import { defineConfig } from 'vitest/config'

// In development the browser talks only to Vite, so cookies stay same-origin as in production.
const backend = process.env.IAM_BACKEND_URL ?? 'http://localhost:8080'
const proxied = ['/api', '/oauth2', '/userinfo', '/connect', '/.well-known']

export default defineConfig({
  plugins: [react(), tailwindcss()],
  resolve: { alias: { '@': fileURLToPath(new URL('./src', import.meta.url)) } },
  server: {
    port: 5173,
    strictPort: true,
    proxy: Object.fromEntries(proxied.map((path) => [path, { target: backend, xfwd: true }])),
  },
  build: {
    target: 'es2023',
    // Fonts and images stay separate files: the content security policy forbids data: fonts.
    assetsInlineLimit: 0,
  },
  test: {
    environment: 'jsdom',
    setupFiles: ['./src/test/setup.ts'],
    include: ['src/**/*.test.{ts,tsx}'],
    restoreMocks: true,
  },
})

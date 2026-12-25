import { readdir, readFile, writeFile } from 'node:fs/promises'
import { join } from 'node:path'
import { fileURLToPath } from 'node:url'
import { brotliCompressSync, gzipSync } from 'node:zlib'
import tailwindcss from '@tailwindcss/vite'
import react from '@vitejs/plugin-react'
import type { Plugin } from 'vite'
import { defineConfig } from 'vitest/config'

// In development the browser talks only to Vite, so cookies stay same-origin as in production.
const backend = process.env.IAM_BACKEND_URL ?? 'http://localhost:8081'
const proxied = ['/api', '/oauth2', '/userinfo', '/connect', '/.well-known']

/** Compresses every text file once, at the highest level, so the server never has to. Fonts already are. */
function precompress(): Plugin {
  return {
    name: 'precompress',
    apply: 'build',
    async writeBundle({ dir }) {
      const entries = await readdir(dir!, { recursive: true })
      const texts = entries.filter((name) => /\.(js|css|svg|html)$/.test(name))
      await Promise.all(
        texts.map(async (name) => {
          const file = join(dir!, name)
          const content = await readFile(file)
          await writeFile(`${file}.br`, brotliCompressSync(content))
          await writeFile(`${file}.gz`, gzipSync(content, { level: 9 }))
        }),
      )
    },
  }
}

export default defineConfig({
  plugins: [react(), tailwindcss(), precompress()],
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

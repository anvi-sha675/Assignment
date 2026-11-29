/// <reference types="vitest" />
import { defineConfig } from 'vite';
import react from '@vitejs/plugin-react';

// The SPA is built into dist/ and packaged into the Spring Boot jar (classpath:/static).
// In development, /api and /actuator are proxied to the Spring Boot app, by default on :8080
// (override with BACKEND_PORT if that port is taken locally).
const backendTarget = `http://localhost:${process.env.BACKEND_PORT ?? 8080}`;

export default defineConfig({
  plugins: [react()],
  server: {
    port: 5173,
    // target/ is Maven output (this folder is also a Maven module); watching jars there can crash
    // the dev server with EBUSY on Windows while a build or a running app holds them
    watch: { ignored: ['**/target/**', '**/playwright-report/**', '**/test-results/**'] },
    proxy: {
      '/api': backendTarget,
      '/actuator': backendTarget,
    },
  },
  build: {
    outDir: 'dist',
    sourcemap: false,
    // no inline scripts or styles: compatible with the strict Content-Security-Policy
    assetsInlineLimit: 0,
    chunkSizeWarningLimit: 900,
  },
  test: {
    environment: 'node',
    include: ['src/**/*.test.ts'],
  },
});

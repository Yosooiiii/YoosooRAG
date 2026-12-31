import { defineConfig } from 'vite'
import vue from '@vitejs/plugin-vue'
import { fileURLToPath, URL } from 'node:url'

export default defineConfig({
  plugins: [vue()],
  resolve: {
    alias: {
      '@': fileURLToPath(new URL('./src', import.meta.url))
    }
  },
  server: {
    port: 5173,
    proxy: {
      '/api': {
        target: 'http://localhost:8080',
        changeOrigin: true
      }
    }
  },
  build: {
    target: 'es2020',
    cssCodeSplit: true,
    sourcemap: false,
    reportCompressedSize: false,
    chunkSizeWarningLimit: 1300,
    rollupOptions: {
      output: {
        manualChunks: {
          tdesign: ['tdesign-vue-next'],
          'tdesign-icons': ['tdesign-icons-vue-next'],
          'vue-vendor': ['vue', 'vue-router', 'pinia', 'axios'],
          'echarts-vendor': ['echarts'],
          'pdf-vendor': ['jspdf', 'html2canvas'],
          markdown: ['marked', 'dompurify']
        }
      }
    }
  }
})

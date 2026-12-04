import { readFileSync } from 'node:fs'
import { fileURLToPath, URL } from 'node:url'
import { defineConfig, loadEnv } from 'vite'

const packageJson = JSON.parse(readFileSync(new URL('./package.json', import.meta.url), 'utf8')) as { version: string }
import vue from '@vitejs/plugin-vue'

export default defineConfig(({ mode }) => {
  // .env 文件里的变量不会自动进 process.env，必须显式 loadEnv 才能在这里读到
  const env = loadEnv(mode, process.cwd(), '')

  return {
    plugins: [vue()],
    define: {
      'import.meta.env.VITE_APP_VERSION': JSON.stringify(packageJson.version),
    },
    resolve: {
      alias: {
        '@': fileURLToPath(new URL('./src', import.meta.url)),
      },
    },
    server: {
      host: '127.0.0.1',
      port: 3000,
      strictPort: true,
      proxy: {
        '/api': {
          // 默认连开发后端 18081（8080 常被 Windows 保留为动态排除端口，绑不上）；
          // 要连别的端口（如验证用实例）时在 .env.*.local 里设 VITE_API_TARGET
          target: env.VITE_API_TARGET || 'http://127.0.0.1:18081',
          changeOrigin: true,
        },
      },
    },
    build: {
      chunkSizeWarningLimit: 2000,
    },
    optimizeDeps: {
      include: ['@antv/x6', 'echarts', '@dagrejs/dagre'],
    },
  }
})

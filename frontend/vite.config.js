import { defineConfig } from 'vite';
import vue from '@vitejs/plugin-vue';
import { resolve } from 'node:path';

// base 用相对路径：构建产物可以直接用 file:// 打开演示，
// 也可以放到 Nginx 的任意子目录下，不需要改代码。
//
// 三种构建模式：
//   npm run build              → dist/          前端 + /api 请求，交给 Spring Boot 托管
//   npm run build:offline      → dist-offline/  在线体验版，接口在浏览器内实现，纯静态即可
//   npm run build:single       → dist-single/   在线体验版单文件，全部内联进一个 HTML
export default defineConfig(({ mode }) => {
  const offline = mode === 'offline' || mode === 'single';
  const single = mode === 'single';

  return {
    base: './',
    plugins: [vue()],
    // 编译期常量：离线构建（offline / single）时前端不再依赖任何后端接口
    define: { __MOCKLENS_OFFLINE__: JSON.stringify(offline) },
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
      outDir: single ? 'dist-single' : offline ? 'dist-offline' : 'dist',
      assetsDir: 'static',
      emptyOutDir: true,
      chunkSizeWarningLimit: 1600,
      cssCodeSplit: !single,
      rollupOptions: offline
        ? {
            input: resolve(process.cwd(), 'index.offline.html'),
            output: single ? { inlineDynamicImports: true } : {}
          }
        : {}
    }
  };
});

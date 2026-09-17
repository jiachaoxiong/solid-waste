/**
 * Vitest 测试配置 —— 前端单元测试与组件测试
 * 使用 happy-dom 作为 DOM 环境，模拟浏览器行为
 */
import { defineConfig } from 'vitest/config'
import vue from '@vitejs/plugin-vue'
import { fileURLToPath, URL } from 'node:url'

export default defineConfig({
  plugins: [vue()],
  resolve: {
    alias: {
      '@': fileURLToPath(new URL('./src', import.meta.url))
    }
  },
  test: {
    /** 使用 happy-dom 模拟浏览器 DOM 环境 */
    environment: 'happy-dom',
    /** 全局注入 describe/it/expect 等测试 API，无需手动 import */
    globals: true,
    /** 测试文件匹配模式 */
    include: ['src/**/__tests__/**/*.test.js'],
    /** CSS 文件处理：测试中忽略样式 */
    css: false
  }
})

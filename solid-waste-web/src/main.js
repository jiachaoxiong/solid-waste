/**
 * 京津冀典型固废综合管理系统 —— 前端应用入口
 *
 * 职责：
 * 1. 创建 Vue 3 应用实例
 * 2. 注册全局插件：Pinia 状态管理、Vue Router 路由、Element Plus UI 组件库
 * 3. 注册所有 Element Plus 图标组件（全局可用）
 * 4. 加载全局样式（设计 Token / 暗色模式 / 基础样式）
 * 5. 挂载应用到 #app 根节点
 */
import { createApp } from 'vue'
import { createPinia } from 'pinia'
import ElementPlus from 'element-plus'
import zhCn from 'element-plus/dist/locale/zh-cn.mjs'
import 'element-plus/dist/index.css'
import * as ElementPlusIconsVue from '@element-plus/icons-vue'
import App from './App.vue'
import router from './router'

/**
 * 全局样式导入（顺序重要：tokens → element-plus 已引入 → dark → global）
 * tokens.css：设计系统 CSS 变量（品牌色、间距、圆角、阴影）
 * dark.css：暗色模式覆盖变量
 * global.css：全局重置样式和通用工具类
 */
import './styles/tokens.css'
import './styles/dark.css'
import './styles/global.css'

/** 创建 Vue 3 应用实例 */
const app = createApp(App)

/**
 * 批量注册所有 Element Plus 图标组件
 * 这样在模板中可以直接使用图标名称作为组件，无需单独导入
 */
for (const [key, component] of Object.entries(ElementPlusIconsVue)) {
  app.component(key, component)
}

app.use(createPinia())     // Pinia 状态管理
app.use(router)            // Vue Router 路由管理
app.use(ElementPlus, { locale: zhCn })  // Element Plus UI 组件库（中文语言包）
app.mount('#app')          // 挂载到 DOM 根节点

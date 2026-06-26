/**
 * 全局 UI 状态管理 —— 侧边栏折叠、暗色模式、面包屑
 */
import { defineStore } from 'pinia'
import { ref } from 'vue'

export const useAppStore = defineStore('app', () => {
  // 侧边栏折叠状态
  const sidebarCollapsed = ref(localStorage.getItem('sidebarCollapsed') === 'true')

  // 主题：light | dark
  const theme = ref(localStorage.getItem('theme') || 'light')

  // 面包屑导航
  const breadcrumbs = ref([])

  // 应用主题到 document
  function applyTheme(t) {
    theme.value = t
    localStorage.setItem('theme', t)
    if (t === 'dark') {
      document.documentElement.setAttribute('data-theme', 'dark')
    } else {
      document.documentElement.removeAttribute('data-theme')
    }
  }

  function toggleTheme() {
    applyTheme(theme.value === 'dark' ? 'light' : 'dark')
  }

  function toggleSidebar() {
    sidebarCollapsed.value = !sidebarCollapsed.value
    localStorage.setItem('sidebarCollapsed', String(sidebarCollapsed.value))
  }

  function setBreadcrumbs(items) {
    breadcrumbs.value = items
  }

  // 初始化时应用主题
  applyTheme(theme.value)

  return {
    sidebarCollapsed, theme, breadcrumbs,
    toggleSidebar, toggleTheme, setBreadcrumbs, applyTheme
  }
})

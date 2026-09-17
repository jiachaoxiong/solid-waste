/**
 * useAppStore 单元测试 —— 全局 UI 状态管理
 *
 * 测试范围：
 * - 侧边栏折叠状态
 * - 主题切换（light/dark）
 * - 面包屑导航
 * - localStorage 持久化
 */
import { describe, it, expect, beforeEach, afterEach } from 'vitest'
import { setActivePinia, createPinia } from 'pinia'
import { useAppStore } from '@/stores/useAppStore'

describe('useAppStore 全局 UI 状态管理', () => {
  beforeEach(() => {
    setActivePinia(createPinia())
    localStorage.clear()
    // 清除 document 上的 data-theme 属性，避免测试间残留
    document.documentElement.removeAttribute('data-theme')
  })

  afterEach(() => {
    document.documentElement.removeAttribute('data-theme')
  })

  describe('sidebarCollapsed 侧边栏折叠', () => {
    it('初始化时应当默认不折叠（false）', () => {
      const store = useAppStore()
      expect(store.sidebarCollapsed).toBe(false)
    })

    it('应当从 localStorage 读取上次的折叠状态', () => {
      localStorage.setItem('sidebarCollapsed', 'true')
      setActivePinia(createPinia())
      const store = useAppStore()
      expect(store.sidebarCollapsed).toBe(true)
    })

    it('toggleSidebar 应当切换折叠状态', () => {
      const store = useAppStore()
      expect(store.sidebarCollapsed).toBe(false)

      store.toggleSidebar()
      expect(store.sidebarCollapsed).toBe(true)

      store.toggleSidebar()
      expect(store.sidebarCollapsed).toBe(false)
    })

    it('toggleSidebar 应当持久化到 localStorage', () => {
      const store = useAppStore()
      store.toggleSidebar()
      expect(localStorage.getItem('sidebarCollapsed')).toBe('true')

      store.toggleSidebar()
      expect(localStorage.getItem('sidebarCollapsed')).toBe('false')
    })
  })

  describe('theme 主题切换', () => {
    it('初始化时应当默认为 light 主题', () => {
      const store = useAppStore()
      expect(store.theme).toBe('light')
    })

    it('应当从 localStorage 读取上次的主题设置', () => {
      localStorage.setItem('theme', 'dark')
      setActivePinia(createPinia())
      const store = useAppStore()
      expect(store.theme).toBe('dark')
    })

    it('applyTheme 设置为 dark 应当给 html 添加 data-theme 属性', () => {
      const store = useAppStore()
      store.applyTheme('dark')

      expect(store.theme).toBe('dark')
      expect(document.documentElement.getAttribute('data-theme')).toBe('dark')
      expect(localStorage.getItem('theme')).toBe('dark')
    })

    it('applyTheme 设置为 light 应当移除 html 的 data-theme 属性', () => {
      const store = useAppStore()
      store.applyTheme('dark')
      store.applyTheme('light')

      expect(store.theme).toBe('light')
      expect(document.documentElement.hasAttribute('data-theme')).toBe(false)
      expect(localStorage.getItem('theme')).toBe('light')
    })

    it('toggleTheme 应当在 light 和 dark 之间切换', () => {
      const store = useAppStore()
      expect(store.theme).toBe('light')

      store.toggleTheme()
      expect(store.theme).toBe('dark')
      expect(document.documentElement.getAttribute('data-theme')).toBe('dark')

      store.toggleTheme()
      expect(store.theme).toBe('light')
      expect(document.documentElement.hasAttribute('data-theme')).toBe(false)
    })
  })

  describe('breadcrumbs 面包屑导航', () => {
    it('初始化时应当为空数组', () => {
      const store = useAppStore()
      expect(store.breadcrumbs).toEqual([])
    })

    it('setBreadcrumbs 应当设置面包屑数据', () => {
      const store = useAppStore()
      const items = [
        { title: '首页', path: '/' },
        { title: '固废市场', path: '/waste-list' }
      ]

      store.setBreadcrumbs(items)

      expect(store.breadcrumbs).toEqual(items)
      expect(store.breadcrumbs).toHaveLength(2)
    })

    it('setBreadcrumbs 传入空数组应当清空面包屑', () => {
      const store = useAppStore()
      store.setBreadcrumbs([{ title: '首页', path: '/' }])
      expect(store.breadcrumbs).toHaveLength(1)

      store.setBreadcrumbs([])
      expect(store.breadcrumbs).toEqual([])
    })
  })

  describe('多个 store 操作组合', () => {
    it('应当独立管理折叠和主题状态', () => {
      const store = useAppStore()
      store.toggleSidebar()
      store.toggleTheme()

      expect(store.sidebarCollapsed).toBe(true)
      expect(store.theme).toBe('dark')
    })
  })
})

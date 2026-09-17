/**
 * useAuthStore 单元测试 —— 认证状态管理
 *
 * 测试范围：
 * - Token 和用户信息的存储与读取
 * - 登录状态计算属性
 * - 角色计算属性
 * - 登录/登出/更新用户信息
 */
import { describe, it, expect, beforeEach } from 'vitest'
import { setActivePinia, createPinia } from 'pinia'
import { useAuthStore } from '@/stores/useAuthStore'

describe('useAuthStore 认证状态管理', () => {
  beforeEach(() => {
    // 每个测试前重置 Pinia 实例，确保状态隔离
    setActivePinia(createPinia())
    // 清空 localStorage，避免测试间相互干扰
    localStorage.clear()
  })

  describe('初始状态', () => {
    it('应当初始化时 token 为空字符串', () => {
      const store = useAuthStore()
      expect(store.token).toBe('')
    })

    it('应当初始化时 userInfo 为 null', () => {
      const store = useAuthStore()
      expect(store.userInfo).toBeNull()
    })

    it('应当初始化时 isLoggedIn 为 false', () => {
      const store = useAuthStore()
      expect(store.isLoggedIn).toBe(false)
    })

    it('应当初始化时 role 为空字符串', () => {
      const store = useAuthStore()
      expect(store.role).toBe('')
    })
  })

  describe('setAuth 设置认证信息', () => {
    it('应当正确设置 token 和 userInfo', () => {
      const store = useAuthStore()
      const token = 'test-jwt-token'
      const userInfo = { userId: 1, username: 'testuser', role: 'PRODUCER' }

      store.setAuth(token, userInfo)

      expect(store.token).toBe(token)
      expect(store.userInfo).toEqual(userInfo)
    })

    it('应当将 token 持久化到 localStorage', () => {
      const store = useAuthStore()
      store.setAuth('my-token', { userId: 1 })

      expect(localStorage.getItem('token')).toBe('my-token')
    })

    it('应当将 userInfo 序列化后持久化到 localStorage', () => {
      const store = useAuthStore()
      store.setAuth('my-token', { userId: 1, username: 'test' })

      const stored = JSON.parse(localStorage.getItem('userInfo'))
      expect(stored.userId).toBe(1)
      expect(stored.username).toBe('test')
    })

    it('setAuth 后 isLoggedIn 应当为 true', () => {
      const store = useAuthStore()
      store.setAuth('token', { userId: 1 })
      expect(store.isLoggedIn).toBe(true)
    })
  })

  describe('logout 退出登录', () => {
    it('应当清空 token 和 userInfo', () => {
      const store = useAuthStore()
      store.setAuth('token', { userId: 1, role: 'PRODUCER' })

      store.logout()

      expect(store.token).toBe('')
      expect(store.userInfo).toBeNull()
      expect(store.isLoggedIn).toBe(false)
    })

    it('应当清除 localStorage 中的认证数据', () => {
      const store = useAuthStore()
      store.setAuth('token', { userId: 1 })

      store.logout()

      expect(localStorage.getItem('token')).toBeNull()
      expect(localStorage.getItem('userInfo')).toBeNull()
    })
  })

  describe('role 计算属性', () => {
    it('应当返回用户信息中的角色', () => {
      const store = useAuthStore()
      store.setAuth('token', { userId: 1, role: 'DISPOSER' })
      expect(store.role).toBe('DISPOSER')
    })

    it('用户信息为 null 时 role 应当返回空字符串', () => {
      const store = useAuthStore()
      expect(store.role).toBe('')
    })

    it('用户信息中无 role 字段时应当返回空字符串', () => {
      const store = useAuthStore()
      store.setAuth('token', { userId: 1 })
      expect(store.role).toBe('')
    })
  })

  describe('setUserInfo 更新用户信息', () => {
    it('应当更新内存中的 userInfo', () => {
      const store = useAuthStore()
      store.setAuth('token', { userId: 1, username: 'old' })

      store.setUserInfo({ userId: 1, username: 'new', role: 'PRODUCER' })

      expect(store.userInfo.username).toBe('new')
      expect(store.userInfo.role).toBe('PRODUCER')
    })

    it('应当同步更新 localStorage', () => {
      const store = useAuthStore()
      store.setAuth('token', { userId: 1 })

      store.setUserInfo({ userId: 1, phone: '13800138000' })

      const stored = JSON.parse(localStorage.getItem('userInfo'))
      expect(stored.phone).toBe('13800138000')
    })

    it('不应当影响已存在的 token', () => {
      const store = useAuthStore()
      store.setAuth('my-token', { userId: 1 })

      store.setUserInfo({ userId: 1, username: 'updated' })

      expect(store.token).toBe('my-token')
    })
  })

  describe('边界情况', () => {
    it('使用空 token 设置认证后 isLoggedIn 应当为 false', () => {
      const store = useAuthStore()
      store.setAuth('', { userId: 1 })
      expect(store.isLoggedIn).toBe(false)
    })

    it('setAuth 传入 null userInfo 应当正常工作', () => {
      const store = useAuthStore()
      store.setAuth('token', null)
      expect(store.userInfo).toBeNull()
    })
  })
})

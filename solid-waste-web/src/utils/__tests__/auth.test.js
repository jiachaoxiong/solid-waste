/**
 * auth.js 工具函数单元测试
 *
 * 测试范围：
 * - Token 的存储/读取/删除
 * - 用户信息的存储/读取/删除
 * - 登录状态判断
 * - 角色获取
 */
import { describe, it, expect, beforeEach, vi } from 'vitest'
import {
  getToken, setToken, removeToken,
  getUserInfo, setUserInfo, removeUserInfo,
  isLoggedIn, getRole,
  logout
} from '@/utils/auth'

describe('auth.js 认证工具函数', () => {
  beforeEach(() => {
    localStorage.clear()
  })

  describe('Token 操作', () => {
    it('setToken 应当将 token 存入 localStorage', () => {
      setToken('my-jwt-token')
      expect(localStorage.getItem('token')).toBe('my-jwt-token')
    })

    it('getToken 应当从 localStorage 读取 token', () => {
      localStorage.setItem('token', 'stored-token')
      expect(getToken()).toBe('stored-token')
    })

    it('getToken 在未设置时应当返回 null', () => {
      expect(getToken()).toBeNull()
    })

    it('removeToken 应当删除 localStorage 中的 token', () => {
      setToken('token-to-remove')
      removeToken()
      expect(localStorage.getItem('token')).toBeNull()
    })

    it('removeToken 在 token 不存在时不应当报错', () => {
      expect(() => removeToken()).not.toThrow()
    })
  })

  describe('用户信息操作', () => {
    it('setUserInfo 应当将用户对象序列化后存入 localStorage', () => {
      const user = { userId: 1, username: 'test', role: 'PRODUCER' }
      setUserInfo(user)

      const stored = JSON.parse(localStorage.getItem('userInfo'))
      expect(stored).toEqual(user)
    })

    it('getUserInfo 应当从 localStorage 读取并反序列化', () => {
      const user = { userId: 2, username: 'admin' }
      localStorage.setItem('userInfo', JSON.stringify(user))

      expect(getUserInfo()).toEqual(user)
    })

    it('getUserInfo 在未设置时应当返回 null', () => {
      expect(getUserInfo()).toBeNull()
    })

    it('removeUserInfo 应当删除 localStorage 中的用户信息', () => {
      setUserInfo({ userId: 1 })
      removeUserInfo()
      expect(localStorage.getItem('userInfo')).toBeNull()
    })
  })

  describe('isLoggedIn 登录状态判断', () => {
    it('token 存在时应当返回 true', () => {
      setToken('valid-token')
      expect(isLoggedIn()).toBe(true)
    })

    it('token 不存在时应当返回 false', () => {
      expect(isLoggedIn()).toBe(false)
    })

    it('token 为空字符串时应当返回 false', () => {
      localStorage.setItem('token', '')
      expect(isLoggedIn()).toBe(false)
    })
  })

  describe('getRole 角色获取', () => {
    it('应当返回用户信息中的 role 字段', () => {
      setUserInfo({ userId: 1, role: 'ADMIN' })
      expect(getRole()).toBe('ADMIN')
    })

    it('未设置用户信息时应当返回空字符串', () => {
      expect(getRole()).toBe('')
    })

    it('用户信息中无 role 字段时应当返回空字符串', () => {
      setUserInfo({ userId: 1 })
      expect(getRole()).toBe('')
    })
  })

  describe('logout 退出登录', () => {
    beforeEach(() => {
      // Mock window.location 防止测试中真的跳转
      vi.stubGlobal('location', { href: '' })
    })

    it('应当清除 token 和用户信息', () => {
      setToken('token')
      setUserInfo({ userId: 1 })

      logout()

      expect(localStorage.getItem('token')).toBeNull()
      expect(localStorage.getItem('userInfo')).toBeNull()
    })

    it('应当重定向到登录页', () => {
      logout()
      expect(window.location.href).toBe('/login')
    })
  })
})

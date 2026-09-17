/**
 * 认证工具函数 —— 封装 localStorage 的 Token 和用户信息操作
 *
 * 注意：
 * 1. 当前 Token 存储在 localStorage，存在 XSS 窃取风险
 * 2. 推荐新代码使用 useAuthStore (Pinia) 获取响应式状态
 * 3. 本文件提供纯函数形式，供路由守卫等非组件上下文使用
 */

/** localStorage 中 Token 的键名 */
const TOKEN_KEY = 'token'

/** localStorage 中用户信息的键名 */
const USER_KEY = 'userInfo'

/**
 * 获取 Token —— 从 localStorage 读取 JWT 令牌
 * @returns {string} Token 字符串，不存在则返回 null
 */
export function getToken() {
  return localStorage.getItem(TOKEN_KEY)
}

/**
 * 设置 Token —— 将 JWT 令牌写入 localStorage
 * @param {string} token JWT 令牌字符串
 */
export function setToken(token) {
  localStorage.setItem(TOKEN_KEY, token)
}

/**
 * 清除 Token —— 从 localStorage 移除 JWT 令牌
 */
export function removeToken() {
  localStorage.removeItem(TOKEN_KEY)
}

/**
 * 获取用户信息 —— 从 localStorage 读取并反序列化
 * @returns {Object|null} 用户信息对象，不存在则返回 null
 */
export function getUserInfo() {
  const info = localStorage.getItem(USER_KEY)
  return info ? JSON.parse(info) : null
}

/**
 * 设置用户信息 —— 将用户对象序列化后存入 localStorage
 * @param {Object} info 用户信息对象
 */
export function setUserInfo(info) {
  localStorage.setItem(USER_KEY, JSON.stringify(info))
}

/**
 * 清除用户信息 —— 从 localStorage 移除用户信息
 */
export function removeUserInfo() {
  localStorage.removeItem(USER_KEY)
}

/**
 * 退出登录 —— 清除 Token 和用户信息，重定向到登录页
 * 会触发整页刷新以确保所有状态被重置
 */
export function logout() {
  removeToken()
  removeUserInfo()
  window.location.href = '/login'
}

/**
 * 检查是否已登录 —— 判断 Token 是否存在
 * @returns {boolean} Token 存在返回 true
 */
export function isLoggedIn() {
  return !!getToken()
}

/**
 * 获取当前用户角色 —— 从用户信息中提取 role 字段
 * @returns {string} 角色标识（PRODUCER / DISPOSER / ADMIN），未登录返回空字符串
 */
export function getRole() {
  return getUserInfo()?.role || ''
}

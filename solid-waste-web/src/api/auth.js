/**
 * 认证 API 模块 —— 登录、注册、获取当前用户
 */
import request from '../utils/request'

/**
 * 登录
 * @param {Object} data 登录表单 { username, password }
 * @returns {Promise} 返回 { code, data: { token, userId, username, role, ... } }
 */
export function login(data) {
  return request.post('/auth/login', data)
}

/**
 * 注册
 * @param {Object} data 注册表单 { username, password, phone, role, enterpriseName }
 * @returns {Promise} 返回 { code, data: { token, userId, ... } }
 */
export function register(data) {
  return request.post('/auth/register', data)
}

/**
 * 获取当前用户信息 —— 通过 JWT Token 获取最新用户数据
 * @returns {Promise} 返回 { code, data: { userId, username, role, ... } }
 */
export function getCurrentUser() {
  return request.get('/auth/current')
}

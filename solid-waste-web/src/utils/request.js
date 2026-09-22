/**
 * Axios 请求封装 —— 统一 HTTP 客户端
 *
 * 职责：
 * 1. 设置 baseURL 和超时时间
 * 2. 请求拦截器：自动附加 JWT Token 到 Authorization 头
 * 3. 响应拦截器：统一处理业务错误码和 HTTP 错误（401 自动跳转登录）
 *
 * 所有 API 模块通过此实例发起请求，无需各自配置拦截器
 */
import axios from 'axios'
import { ElMessage } from 'element-plus'

const request = axios.create({
  baseURL: '/api',
  timeout: 15000
})

/**
 * 请求拦截器 —— 添加 JWT Token
 *
 * ⚠️ 安全提示：
 * 当前 Token 存储在 localStorage，存在 XSS 窃取风险。
 * 生产环境建议改用 httpOnly Cookie（需后端配合）或使用短期 Token + 刷新机制。
 * 开发阶段请确保：
 *   1. 不执行不可信的第三方脚本
 *   2. CSP 头配置正确
 *   3. 不将 token 暴露在 URL 参数中
 */
request.interceptors.request.use(
  config => {
    const token = localStorage.getItem('token')
    if (token) {
      config.headers.Authorization = `Bearer ${token}`
    }
    return config
  },
  error => Promise.reject(error)
)

// 响应拦截器 —— 统一处理错误
request.interceptors.response.use(
  response => {
    const res = response.data
    if (res.code !== 200) {
      ElMessage.error(res.message || '请求失败')
      return Promise.reject(new Error(res.message))
    }
    return res
  },
  error => {
    const status = error.response?.status
    // 后端在 4xx / 5xx 时同样返回统一 Result（含友好 message），优先取它。
    // 若直接用 error.message，用户会看到 axios 的英文技术信息，
    // 例如 429 显示成 "Request failed with status code 429"，
    // 而 403「权限不足」、429「请求过于频繁」这类提示本应由后端给出。
    const serverMessage = error.response?.data?.message

    if (status === 401) {
      localStorage.removeItem('token')
      localStorage.removeItem('userInfo')
      window.location.href = '/login'
    }
    ElMessage.error(serverMessage || error.message || '网络异常')
    return Promise.reject(error)
  }
)

export default request

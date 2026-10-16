/**
 * AI 模块 API —— 智能客服对话、知识库管理、文档上传
 */
import request from '../utils/request'

/**
 * AI 智能客服对话
 * 不传任何身份参数：后端只认 Authorization 头里的 JWT（见 AiController#currentUserIdOrAnonymous），
 * 请求体/查询串里的 userId 一律不生效 —— 因此这里刻意不再带 userId（曾经带过，是无效参数）
 */
export function aiChat(data) {
  return request.post('/public/ai/chat', data)
}

/**
 * 清空当前登录用户的对话记忆（需登录）
 * 只清"多轮上下文"，不删除已落库的问答记录；匿名用户没有记忆，调用无意义
 */
export function clearChatMemory() {
  return request.delete('/ai/chat/memory')
}

/** 获取知识库列表 */
export function getKnowledgeBaseList(workspaceId = 0) {
  return request.get('/admin/knowledge-base/list', { params: { workspaceId } })
}

/** 创建知识库 */
export function createKnowledgeBase(data) {
  return request.post('/admin/knowledge-base', data)
}

/** 删除知识库 */
export function deleteKnowledgeBase(kbId) {
  return request.delete(`/admin/knowledge-base/${kbId}`)
}

/** 上传文档 */
export function uploadDocument(kbId, file) {
  const formData = new FormData()
  formData.append('file', file)
  return request.post(`/admin/knowledge-base/${kbId}/document`, formData, {
    headers: { 'Content-Type': 'multipart/form-data' },
    // 上传是同步处理：Tika 解析 + 多次 Embedding + 1 次回读验证，
    // 全局 15s 超时对稍大的文档不够用（超时后前端报错，但服务端其实还在跑并已产生费用）
    timeout: 120000
  })
}

/**
 * 重建知识库下全部文档的向量
 * 用于修复"文档显示已完成、但检索不到内容"（向量库重启丢数据/索引未生效）
 */
export function rebuildVectors(kbId) {
  // 耗时与文档量成正比，必须单独放宽超时，不能用全局的 15s
  return request.post(`/admin/knowledge-base/${kbId}/rebuild-vectors`, null, {
    timeout: 300000
  })
}

/** 获取文档列表 */
export function getDocumentList(kbId) {
  return request.get(`/admin/knowledge-base/${kbId}/document`)
}

/** 删除文档 */
export function deleteDocument(docId) {
  return request.delete(`/admin/knowledge-base/document/${docId}`)
}

/**
 * 查询某个月的企业 AI 用量（管理员接口，只读）
 * 按企业统计、不按账号：同一家企业下的多个员工会合并成一行 —— 这正是"多开账号绕不过配额"的体现
 * @param {string} [month] 统计月份 'yyyy-MM'；不传时由后端取当前月
 *   （后端口径是 Asia/Shanghai，不是浏览器时区；响应里的 data.month 才是真正生效的月份）
 */
export function getAiUsage(month) {
  return request.get('/admin/ai-usage', { params: month ? { month } : {} })
}

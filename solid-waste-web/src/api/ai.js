import request from '../utils/request'

/** AI 智能客服对话 */
export function aiChat(data) {
  return request.post('/public/ai/chat', data, {
    params: { userId: getUserId() }
  })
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
    headers: { 'Content-Type': 'multipart/form-data' }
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

/** 从 localStorage 获取当前用户ID */
function getUserId() {
  try {
    const userInfo = JSON.parse(localStorage.getItem('userInfo') || '{}')
    return userInfo.id || 0
  } catch {
    return 0
  }
}

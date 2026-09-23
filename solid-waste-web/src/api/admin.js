/**
 * 管理后台 API 模块 —— 企业审核、分类管理
 */
import request from '../utils/request'

/** 企业审核列表（合并产生/处置企业） */
export function getEnterpriseAuditList(params) {
  return request.get('/admin/enterprise/list', { params })
}

/**
 * 审核通过
 *
 * 必须同时传 type 与 id：产生企业与处置企业分属两张表、主键各自自增，
 * 合并列表里会出现 id 相同但类型不同的两条记录。只传 id 会让后端无法确定审哪一条，
 * 历史上正是因此把处置企业审成了同 id 的产生企业。
 *
 * @param {string} type 企业类型（'PRODUCER' | 'DISPOSER'），取自列表行的 row.type
 * @param {number} id   企业ID
 */
export function approveEnterprise(type, id) {
  return request.put(`/admin/enterprise/${type}/${id}/approve`)
}

/**
 * 审核驳回
 *
 * @param {string} type   企业类型（'PRODUCER' | 'DISPOSER'），取自列表行的 row.type
 * @param {number} id     企业ID
 * @param {string} reason 驳回原因（后端暂未持久化）
 */
export function rejectEnterprise(type, id, reason) {
  return request.put(`/admin/enterprise/${type}/${id}/reject`, null, { params: { reason } })
}

/** 分类列表 */
export function getCategoryList() {
  return request.get('/admin/category/list')
}

/** 新增分类 */
export function addCategory(data) {
  return request.post('/admin/category', data)
}

/** 修改分类 */
export function updateCategory(id, data) {
  return request.put(`/admin/category/${id}`, data)
}

/** 删除分类 */
export function deleteCategory(id) {
  return request.delete(`/admin/category/${id}`)
}

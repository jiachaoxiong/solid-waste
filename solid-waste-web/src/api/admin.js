/**
 * 管理后台 API 模块 —— 企业审核、分类管理
 */
import request from '../utils/request'

/** 企业审核列表（合并产生/处置企业） */
export function getEnterpriseAuditList(params) {
  return request.get('/admin/enterprise/list', { params })
}

/** 审核通过 */
export function approveEnterprise(id) {
  return request.put(`/admin/enterprise/${id}/approve`)
}

/** 审核驳回 */
export function rejectEnterprise(id, reason) {
  return request.put(`/admin/enterprise/${id}/reject`, null, { params: { reason } })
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

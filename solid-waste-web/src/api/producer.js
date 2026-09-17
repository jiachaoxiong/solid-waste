/**
 * 产生企业 API 模块 —— 企业信息、固废发布与管理、订单确认与评价
 */
import request from '../utils/request'

/** 获取企业信息 */
export function getEnterpriseInfo(userId) {
  return request.get('/producer/enterprise/info', { params: { userId } })
}

/** 更新企业信息 */
export function updateEnterprise(userId, data) {
  return request.put('/producer/enterprise/info', data, { params: { userId } })
}

/** 发布固废 */
export function publishWaste(producerId, data) {
  return request.post('/producer/waste/publish', data, { params: { producerId } })
}

/** 修改固废 */
export function updateWaste(wasteId, data) {
  return request.put(`/producer/waste/${wasteId}`, data)
}

/** 下架固废 */
export function offlineWaste(wasteId) {
  return request.delete(`/producer/waste/${wasteId}`)
}

/** 查询我的固废 */
export function getMyWaste(producerId, page, size) {
  return request.get('/producer/waste/list', { params: { producerId, page, size } })
}

/** 确认处置方案 */
export function confirmOrder(orderId, producerId) {
  return request.put(`/producer/order/${orderId}/confirm`, null, { params: { producerId } })
}

/** 确认完成并评价 */
export function completeOrder(orderId, producerId, rating, remark) {
  return request.put(`/producer/order/${orderId}/complete`, null, { params: { producerId, rating, remark } })
}

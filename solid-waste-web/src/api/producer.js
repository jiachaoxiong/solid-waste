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

/**
 * 获取【当前产生企业自己】的工作台概览
 *
 * 与 `@/api/public` 的 getOverview() 口径完全不同，不要混用：
 *   - getOverview()          → 平台级全表计数，匿名可访问，回答"平台上总共有多少"
 *   - getProducerOverview()  → 按登录企业过滤，需要 PRODUCER 身份，回答"我这个企业有多少"
 *
 * 历史教训：工作台曾经用 getOverview() 填充「我的固废」，于是没有发布过任何固废的
 * 新企业也会看到"我的固废 11 条"（那是全平台的累计发布数）。
 *
 * 无需传企业ID：统计范围完全由后端从 JWT 推导，客户端无法指定统计哪个企业。
 */
export function getProducerOverview() {
  return request.get('/producer/statistics/overview')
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

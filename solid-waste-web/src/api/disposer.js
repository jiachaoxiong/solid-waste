/**
 * 处置企业 API 模块 —— 企业信息、固废市场浏览、处置方案、订单、运输路线、再生产品
 */
import request from '../utils/request'

/** 获取处置企业信息 */
export function getEnterpriseInfo(userId) {
  return request.get('/disposer/enterprise/info', { params: { userId } })
}

/** 更新处置企业信息 */
export function updateEnterprise(userId, data) {
  return request.put('/disposer/enterprise/info', data, { params: { userId } })
}

/** 浏览固废市场 */
export function browseMarket(params) {
  return request.get('/disposer/waste/market', { params })
}

/** 提交处置方案 */
export function submitPlan(disposerId, data) {
  return request.post('/disposer/plan/submit', data, { params: { disposerId } })
}

/** 查询处置订单列表 */
export function getOrderList(disposerId, status, page, size) {
  return request.get('/disposer/order/list', { params: { disposerId, status, page, size } })
}

/** 获取订单详情 */
export function getOrderDetail(orderId) {
  return request.get(`/disposer/order/${orderId}`)
}

/** 更新处置进度 */
export function updateProgress(orderId, status, userId) {
  return request.put(`/disposer/order/${orderId}/progress`, null, { params: { status, userId } })
}

/** 取消订单 */
export function cancelOrder(orderId, userId) {
  return request.put(`/disposer/order/${orderId}/cancel`, null, { params: { userId } })
}

/** 计算运输路线 */
export function calculateRoute(params) {
  return request.get('/disposer/route/calculate', { params })
}

/** 根据订单计算路线 */
export function calculateRouteByOrder(orderId) {
  return request.get(`/disposer/route/order/${orderId}`)
}

/** 产品列表 */
export function getProducts(disposerId) {
  return request.get('/disposer/product/list', { params: { disposerId } })
}

/** 添加产品 */
export function addProduct(disposerId, data) {
  return request.post('/disposer/product', data, { params: { disposerId } })
}

/** 修改产品 */
export function updateProduct(productId, data) {
  return request.put(`/disposer/product/${productId}`, data)
}

/** 删除产品 */
export function deleteProduct(productId) {
  return request.delete(`/disposer/product/${productId}`)
}

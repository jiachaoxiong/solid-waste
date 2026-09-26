/**
 * 公开 API 模块 —— 无需登录即可访问的接口：固废列表/详情、数据概览、分类树
 */
import request from '../utils/request'

/** 获取固废公开列表 */
export function getWasteList(params) {
  return request.get('/public/waste/list', { params })
}

/** 获取固废详情 */
export function getWasteDetail(id) {
  return request.get(`/public/waste/${id}`)
}

/** 获取平台数据概览 */
export function getOverview() {
  return request.get('/public/statistics/overview')
}

/** 获取区域统计数据 */
export function getRegionStats() {
  return request.get('/public/statistics/region')
}

/**
 * 获取固废分类统计
 * <p>
 * 返回元素形如 `{ categoryName, categoryCode, wasteCount, totalQuantity, children }`。
 * 注意**一级分类即使为 0 也会返回**，画饼图前需要自行过滤掉 0 值。
 */
export function getCategoryStats() {
  return request.get('/public/statistics/category')
}

/**
 * 获取各城市固废发布量
 * <p>
 * 返回元素形如 `{ cityName, wasteCount }`，按数量降序。
 * 各城市之和恒等于概览接口的「固废发布总量」（都是固废全表计数）。
 */
export function getCityStats() {
  return request.get('/public/statistics/city')
}

/**
 * 获取最近若干自然月的订单趋势
 * <p>
 * 返回元素形如 `{ month, createdOrders, completedOrders }`，月份为 `yyyy-MM` 且**连续**（无数据补 0）。
 * 两个指标都按「事件发生月」归属，因此某月"完成 > 发布"是正常现象。
 *
 * @param {number} months 回溯月份数（含当月），服务端会夹到 1~24，默认 12
 */
export function getOrderTrend(months = 12) {
  return request.get('/public/statistics/order-trend', { params: { months } })
}

/** 获取固废分类 */
export function getCategories() {
  return request.get('/public/category/tree')
}

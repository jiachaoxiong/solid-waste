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

/** 获取固废分类 */
export function getCategories() {
  return request.get('/public/category/tree')
}

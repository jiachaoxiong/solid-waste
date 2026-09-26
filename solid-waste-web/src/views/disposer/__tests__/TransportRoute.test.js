/**
 * TransportRoute 组件测试 —— 守护「路线算不出来时，页面必须说清原因、且不牵连订单信息」
 *
 * 背景（真实缺陷，2026-09-26）：
 * 处置端「处置订单」页的「运输路线」按钮没有状态条件，点进去的是 `/disposer/route/:orderId`。
 * 该页并行请求两个接口：
 *   ① `GET /api/disposer/route/order/{orderId}` → RouteResultVO（总距离/耗时/成本）
 *   ② `GET /api/disposer/order/{orderId}`       → 订单详情（固废名称/产生企业）
 *
 * 实测现象：整页所有指标都是 `--`，顶部一条「服务器内部错误，请联系管理员」。
 *
 * 两个独立问题：
 *  1. **后端**：订单关联的固废与处置企业都没有经纬度（前端全项目没有录入经纬度的输入框），
 *     `calculateRouteByOrder` 带着 null 走到 Haversine 公式抛 NPE → 500。
 *     → 已改为抛出带原因的 BusinessException（见 RouteServiceImplTest）。
 *  2. **前端**：用 `Promise.all` 并行请求 + catch 里构造一个"全是 --"的假对象，
 *     于是 ① 路线失败会把已经成功的 ② 一起丢掉（「固废名称/产生企业」也变成 `--`），
 *     ② 页面看上去像"正常加载、只是没数据"，真实原因被完全吞掉。
 *
 * 本文件锁定的就是第 2 点：失败时**必须**把后端给的原因显示出来，且订单信息照常展示。
 */
import { describe, it, expect, vi, beforeEach } from 'vitest'
import { mount, flushPromises } from '@vue/test-utils'
import { createPinia } from 'pinia'
import ElementPlus from 'element-plus'
import { createRouter, createMemoryHistory } from 'vue-router'

vi.mock('@/api/disposer', () => ({
  calculateRouteByOrder: vi.fn(),
  getOrderDetail: vi.fn()
}))

import { calculateRouteByOrder, getOrderDetail } from '@/api/disposer'
import TransportRoute from '@/views/disposer/TransportRoute.vue'

async function mountPage() {
  const router = createRouter({
    history: createMemoryHistory(),
    routes: [{ path: '/disposer/route/:orderId', name: 'TransportRoute', component: TransportRoute }]
  })
  router.push('/disposer/route/38')
  await router.isReady()

  return mount(TransportRoute, {
    global: { plugins: [router, ElementPlus, createPinia()] }
  })
}

/** 订单详情接口的返回（形状取自 DisposalOrderVO） */
const order = {
  id: 38,
  wasteName: '钢渣',
  producerName: '北京建筑集团',
  agreedQuantity: 1,
  quotedPrice: 1000,
  declaredDistance: 25.5
}

describe('运输路线页 TransportRoute', () => {
  beforeEach(() => {
    vi.clearAllMocks()
  })

  it('路线计算成功时展示 distanceKm / estimatedHours（原缺陷：读的是不存在的 distance/duration）', async () => {
    calculateRouteByOrder.mockResolvedValue({
      data: { distanceKm: 120.5, estimatedHours: 2.01, estimatedCost: 964, fromCache: false }
    })
    getOrderDetail.mockResolvedValue({ data: order })

    const wrapper = await mountPage()
    await flushPromises()

    const text = wrapper.text()
    // 系统估算的几个数字必须显示出来，而不是只剩"公里/小时"两个字
    expect(text).toContain('120.5')
    expect(text).toContain('2.01')
    expect(text).toContain('964')
    // 申报里程同时展示，并与系统估算分开标注
    expect(text).toContain('25.5')
    expect(text).toContain('处置企业申报')
    expect(text).toContain('系统估算距离')
    // 起终点信息里的订单侧数据
    expect(text).toContain('钢渣')
    expect(text).toContain('北京建筑集团')
    // 成功时不应出现错误提示
    expect(text).not.toContain('无法计算运输路线')
  })

  it('路线失败时必须显示后端给的原因（原缺陷：被吞成满屏 --）', async () => {
    // 拦截器对业务异常 reject 出的是 new Error(res.message)
    calculateRouteByOrder.mockRejectedValue(new Error('固废的存放位置缺少经纬度坐标，无法计算运输路线'))
    getOrderDetail.mockResolvedValue({ data: order })

    const wrapper = await mountPage()
    await flushPromises()

    expect(wrapper.text()).toContain('无法计算运输路线')
    expect(wrapper.text()).toContain('固废的存放位置缺少经纬度坐标')
  })

  it('路线失败不得牵连订单信息：固废名称/产生企业仍要显示（原缺陷：Promise.all 一起丢）', async () => {
    calculateRouteByOrder.mockRejectedValue(new Error('处置企业的地址缺少经纬度坐标，无法计算运输路线'))
    getOrderDetail.mockResolvedValue({ data: order })

    const wrapper = await mountPage()
    await flushPromises()

    expect(wrapper.text()).toContain('钢渣')
    expect(wrapper.text()).toContain('北京建筑集团')
  })

  it('路线失败时不再伪造"正常的空数据"：系统估算显示 --，但申报里程仍在', async () => {
    calculateRouteByOrder.mockRejectedValue(new Error('订单不存在'))
    getOrderDetail.mockResolvedValue({ data: order })

    const wrapper = await mountPage()
    await flushPromises()

    const text = wrapper.text()
    // 概览卡在失败时不再整块消失：申报里程来自订单详情，与路线接口无关，仍应展示
    expect(text).toContain('运输路线概览')
    expect(text).toContain('25.5')
    // 系统估算那三张卡必须是 --（"算不出来"），不能渲染成 0 冒充结果
    expect(text).not.toContain('预估成本 0')
  })

  it('两个接口都失败时也要能渲染并给出提示，而不是白屏', async () => {
    calculateRouteByOrder.mockRejectedValue(new Error('boom'))
    getOrderDetail.mockRejectedValue(new Error('boom'))

    const wrapper = await mountPage()
    await flushPromises()

    expect(wrapper.text()).toContain('运输路线')
    expect(wrapper.text()).toContain('无法计算运输路线')
  })

  it('系统估算为 0 时要解释原因，并指向申报里程（同城两端按城市中心点兜底后重合）', async () => {
    // 后端在缺少精确坐标时会按城市中心点兜底；同城两端因此是同一个点
    calculateRouteByOrder.mockResolvedValue({
      data: { distanceKm: 0, estimatedHours: 0, estimatedCost: 0, fromCache: false }
    })
    getOrderDetail.mockResolvedValue({ data: order })

    const wrapper = await mountPage()
    await flushPromises()

    const text = wrapper.text()
    expect(text).toContain('系统估算距离为 0')
    expect(text).toContain('城市')
    // 解释里必须把用户引到真正可用的那个数（申报里程）
    expect(text).toContain('以申报的 25.5 公里为准')
    // 估算为 0 时，耗时/成本不能渲染成 0 —— 那是"算不出来"，不是"0 小时/0 元"
    expect(text).not.toContain('预估成本 0')
  })

  it('系统估算为 0 且订单未申报里程时，只解释、不编造数字', async () => {
    calculateRouteByOrder.mockResolvedValue({
      data: { distanceKm: 0, estimatedHours: 0, estimatedCost: 0, fromCache: false }
    })
    getOrderDetail.mockResolvedValue({ data: { ...order, declaredDistance: null } })

    const wrapper = await mountPage()
    await flushPromises()

    expect(wrapper.text()).toContain('未申报运输里程')
  })

  it('距离正常时不应出现 0 公里的解释', async () => {
    calculateRouteByOrder.mockResolvedValue({
      data: { distanceKm: 25.5, estimatedHours: 0.43, estimatedCost: 204, fromCache: false }
    })
    getOrderDetail.mockResolvedValue({ data: order })

    const wrapper = await mountPage()
    await flushPromises()

    expect(wrapper.text()).not.toContain('系统估算距离为 0')
  })
})

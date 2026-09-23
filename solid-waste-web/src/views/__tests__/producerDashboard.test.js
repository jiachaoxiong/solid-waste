/**
 * 产生企业工作台 Dashboard 组件测试 —— 守护「指标必须按当前企业口径」这一契约
 *
 * 背景（真实缺陷，2026-09-23 修复）：
 * 工作台曾经调用 `@/api/public` 的 getOverview()（**平台级全表计数**，匿名接口），
 * 把 `totalWastePublished` 当成「我的固废」、把 `totalDisposers` 当成该企业的处置企业数。
 * 后果：一个没有发布过任何固废的新企业，工作台显示「我的固废 11 条」
 * （那是全平台累计发布数），而点进「我的固废」列表却是空的。
 *
 * 因此本测试断言的核心是：**指标来自按企业过滤的接口**，
 * 且新企业（全 0）必须显示 0 —— 而不是平台总量。
 */
import { describe, it, expect, vi, beforeEach } from 'vitest'
import { mount, flushPromises } from '@vue/test-utils'
import { createPinia, setActivePinia } from 'pinia'
import ElementPlus from 'element-plus'

/** 打桩两个数据源，用于断言"用了哪一个" */
vi.mock('@/api/producer', () => ({ getProducerOverview: vi.fn(() => Promise.resolve({ data: {} })) }))
vi.mock('@/api/public', () => ({ getOverview: vi.fn(() => Promise.resolve({ data: {} })) }))

import { getProducerOverview } from '@/api/producer'
import { getOverview } from '@/api/public'
import Dashboard from '@/views/producer/Dashboard.vue'

/** 挂载工作台并等待 onMounted 里的加载完成 */
async function mountDashboard(responseData) {
  getProducerOverview.mockResolvedValue({ data: responseData })
  const wrapper = mount(Dashboard, { global: { plugins: [ElementPlus] } })
  await flushPromises()
  return wrapper
}

/** 取某张卡片的数值（按 label 定位 StatCard） */
function cardValue(wrapper, label) {
  const card = wrapper.findAll('.stat-card').find((c) => c.text().includes(label))
  expect(card, `应存在标签为「${label}」的卡片`).toBeTruthy()
  return card.find('.stat-value').text()
}

describe('产生企业工作台 Dashboard', () => {
  beforeEach(() => {
    vi.clearAllMocks()
    setActivePinia(createPinia())
  })

  it('必须使用按企业过滤的接口，而不是平台级概览', async () => {
    await mountDashboard({ myWasteCount: 3, partnerDisposers: 2 })

    expect(getProducerOverview).toHaveBeenCalledTimes(1)
    // 关键断言：平台级概览接口不能再被调用（它返回的是全平台总量）
    expect(getOverview).not.toHaveBeenCalled()
  })

  it('新企业（全 0）应显示 0，而不是平台总数', async () => {
    // 把平台级接口也打桩成"真实的平台总量"（11 条固废 / 6 家处置企业）。
    // 这样即使有人把实现改回 getOverview()，本用例也能真正抓到 ——
    // 否则平台接口返回空对象、卡片兜底成 0，断言会假通过。
    getOverview.mockResolvedValue({ data: { totalWastePublished: 11, totalDisposers: 6 } })

    const wrapper = await mountDashboard({ myWasteCount: 0, partnerDisposers: 0 })

    expect(cardValue(wrapper, '我的固废')).toBe('0条')
    expect(cardValue(wrapper, '合作处置企业')).toBe('0家')
    // 反例守卫：绝不能出现平台级的 11 条 / 6 家
    expect(wrapper.text()).not.toContain('11条')
    expect(wrapper.text()).not.toContain('6家')
  })

  it('两个指标按接口返回值渲染', async () => {
    const wrapper = await mountDashboard({ myWasteCount: 7, partnerDisposers: 3 })

    expect(cardValue(wrapper, '我的固废')).toBe('7条')
    expect(cardValue(wrapper, '合作处置企业')).toBe('3家')
  })

  it('卡片标签应写明是「合作」处置企业，避免被读成平台总量', async () => {
    const wrapper = await mountDashboard({ myWasteCount: 1, partnerDisposers: 1 })

    expect(wrapper.text()).toContain('合作处置企业')
  })

  it('订单两个指标尚未实现，应保持 -- 而不是填 0', async () => {
    const wrapper = await mountDashboard({ myWasteCount: 1, partnerDisposers: 1 })

    // 填 0 会被误读成"真的没有订单"，'--' 才能表达"没这个指标"
    expect(cardValue(wrapper, '进行中订单')).toBe('--')
    expect(cardValue(wrapper, '已完成订单')).toBe('--')
  })

  it('接口字段缺失时兜底为 0，不应显示 undefined', async () => {
    const wrapper = await mountDashboard({})

    expect(cardValue(wrapper, '我的固废')).toBe('0条')
    expect(cardValue(wrapper, '合作处置企业')).toBe('0家')
  })
})

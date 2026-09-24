/**
 * PlanSubmit 组件测试 —— 守护「固废信息未到达时页面也必须能渲染」
 *
 * 背景（真实缺陷，2026-09-23 修复）：
 * 从「固废市场」点「制定方案」跳转到 /disposer/plan/:wasteId 是**整页白屏**，
 * 连侧边栏都不渲染。
 *
 * 根因：可处置量输入框写的是 {@code :min="0.1" :max="maxCapacity"}，而
 *
 *     const maxCapacity = computed(() => wasteInfo.value?.quantity || 0)
 *
 * 在 onMounted 拿到固废数据**之前**算出 0，于是 min(0.1) > max(0)。
 * Element Plus 的 el-input-number 对这种入参直接抛
 * {@code ElementPlusError: [InputNumber] min should not be greater than max}，
 * 而它发生在**渲染期**，会把整棵组件树一起打挂 —— 所以白的是整页而不只是内容区。
 *
 * 注意这不是"偶发"或"数据问题"：只要进入该页面就必然先经历 wasteInfo === null，
 * 因此**100% 复现**，与具体是哪条固废无关。
 */
import { describe, it, expect, vi, beforeEach } from 'vitest'
import { mount, flushPromises } from '@vue/test-utils'
import { createPinia } from 'pinia'
import ElementPlus from 'element-plus'
import { createRouter, createMemoryHistory } from 'vue-router'

vi.mock('@/api/disposer', () => ({ submitPlan: vi.fn(() => Promise.resolve({})) }))
vi.mock('@/api/public', () => ({ getWasteDetail: vi.fn() }))

import { getWasteDetail } from '@/api/public'
import PlanSubmit from '@/views/disposer/PlanSubmit.vue'

/** 挂载页面（带一个最小的路由，用于提供 route.params.wasteId） */
async function mountPage() {
  const router = createRouter({
    history: createMemoryHistory(),
    routes: [{ path: '/disposer/plan/:wasteId', name: 'PlanSubmit', component: PlanSubmit }]
  })
  router.push('/disposer/plan/22')
  await router.isReady()

  return mount(PlanSubmit, {
    global: { plugins: [router, ElementPlus, createPinia()] }
  })
}

const waste = {
  id: 22,
  wasteName: '钢渣',
  categoryName: '工业固废',
  quantity: 1,
  hazardLevel: 1,
  enterpriseName: '北京化工有限公司',
  enterpriseCity: '北京市'
}

describe('提交处置方案页 PlanSubmit', () => {
  beforeEach(() => {
    vi.clearAllMocks()
  })

  it('固废信息尚未返回时也必须能渲染（原缺陷：此状态直接白屏）', async () => {
    // 模拟"请求还没回来"：永不 resolve
    getWasteDetail.mockReturnValue(new Promise(() => {}))

    const wrapper = await mountPage()
    await flushPromises()

    // 旧实现会在这里抛 ElementPlusError: [InputNumber] min should not be greater than max
    expect(wrapper.text()).toContain('提交处置方案')
    // 数据没到时不应显示"不超过固废总量 undefined 吨"
    expect(wrapper.text()).not.toContain('undefined')
  })

  it('请求失败时也要能渲染，而不是白屏', async () => {
    getWasteDetail.mockRejectedValue(new Error('waste not found'))

    const wrapper = await mountPage()
    await flushPromises()

    expect(wrapper.text()).toContain('提交处置方案')
  })

  it('加载到固废信息后展示概览，并把可处置量上限收紧为固废总量', async () => {
    getWasteDetail.mockResolvedValue({ data: waste })

    const wrapper = await mountPage()
    await flushPromises()

    expect(wrapper.text()).toContain('钢渣')
    expect(wrapper.text()).toContain('不超过固废总量 1 吨')
  })

  it('加载后表单的固废ID与可处置量应被预填', async () => {
    getWasteDetail.mockResolvedValue({ data: waste })

    const wrapper = await mountPage()
    await flushPromises()

    // 页面上第一个 el-input-number 就是"可处置量"，其内部 input 应被预填为固废总量
    // 注意显示格式：该控件带 :precision="2"，所以 1 会渲染成 "1.00"
    const numbers = wrapper.findAll('.el-input-number input')
    expect(numbers.length).toBeGreaterThan(0)
    expect(numbers[0].element.value).toBe('1.00')
  })
})

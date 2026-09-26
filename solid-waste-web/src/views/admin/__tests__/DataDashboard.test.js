/**
 * DataDashboard 组件测试 —— 守住「大屏上的每个数字都来自后端真实接口」
 *
 * 背景（真实缺陷，2026-09-26 用户质疑"数据大屏的数据不是真实的吧"）：
 *  - 四个图表的取值全部是写死在本文件里的常量数组（`cityData` / `categoryData` /
 *    `orderTrend` / `regionCompare`），从头到尾没调过接口：
 *    城市柱状图 13 个城市、最高 85；分类饼图 45/28/18/9；月度趋势一条漂亮的 12 个月曲线。
 *  - 顶部「订单完成率」读的是 `res.data.completionRate`，而 `OverviewVO` **没有这个字段**
 *    → `undefined || 0` → 永远显示 0.0%，且不报错、不警告。
 *  - 真实数据其实很朴素：13 条固废分布在 4 个城市（北京 6 / 天津 4 / 石家庄 2 / 唐山 1）、
 *    3 个一级分类（工业固废 10 / 危险废物 2 / 建筑垃圾 1）、订单只有两个月（2026-06 共 25、2026-09 共 2）、
 *    完成率 8/27 ≈ 29.6%。
 *
 * 本文件锁定的就是这两点：**图表数据必须来自接口**、**完成率必须显示真实值**。
 * 反事实：把组件换回写死常量的实现后，下面的断言会立刻失败（图表的 x 轴会变成 13 个城市）。
 */
import { describe, it, expect, vi, beforeEach } from 'vitest'
import { mount, flushPromises } from '@vue/test-utils'
import ElementPlus from 'element-plus'

/** 收集所有被创建的图表实例，便于逐个检查 setOption 的入参 */
const chartInstances = []

vi.mock('echarts', () => ({
  init: vi.fn(() => {
    const instance = { setOption: vi.fn(), resize: vi.fn(), dispose: vi.fn() }
    chartInstances.push(instance)
    return instance
  }),
  // 城市柱状图用到了渐变对象，桩一个可 new 的构造函数即可
  graphic: { LinearGradient: function LinearGradient() {} }
}))

vi.mock('@/api/public', () => ({
  getOverview: vi.fn(),
  getCityStats: vi.fn(),
  getCategoryStats: vi.fn(),
  getOrderTrend: vi.fn(),
  getRegionStats: vi.fn()
}))

import { getOverview, getCityStats, getCategoryStats, getOrderTrend, getRegionStats } from '@/api/public'
import DataDashboard from '@/views/admin/DataDashboard.vue'

/** 真实库里的数据（2026-09-26 实测），用来断言"页面显示的就是这些" */
const REAL_OVERVIEW = {
  totalProducers: 8,
  totalDisposers: 7,
  totalWastePublished: 13,
  completionRate: 29.62962962962963
}

function mockAllSuccess() {
  getOverview.mockResolvedValue({ data: REAL_OVERVIEW })
  getCityStats.mockResolvedValue({
    data: [
      { cityName: '北京市', wasteCount: 6 },
      { cityName: '天津市', wasteCount: 4 },
      { cityName: '石家庄市', wasteCount: 2 },
      { cityName: '唐山市', wasteCount: 1 }
    ]
  })
  getCategoryStats.mockResolvedValue({
    data: [
      { categoryName: '工业固废', wasteCount: 10, children: [] },
      { categoryName: '危险废物', wasteCount: 2, children: [] },
      { categoryName: '建筑垃圾', wasteCount: 1, children: [] },
      // 一级分类即使为 0 也会被接口返回，饼图必须滤掉它
      { categoryName: '生活垃圾', wasteCount: 0, children: [] }
    ]
  })
  getOrderTrend.mockResolvedValue({
    data: [
      { month: '2026-06', createdOrders: 25, completedOrders: 8 },
      { month: '2026-07', createdOrders: 0, completedOrders: 0 },
      { month: '2026-09', createdOrders: 2, completedOrders: 0 }
    ]
  })
  getRegionStats.mockResolvedValue({
    data: [
      { regionName: '北京', producerCount: 3, disposerCount: 2, wasteCount: 6 },
      { regionName: '天津', producerCount: 2, disposerCount: 2, wasteCount: 4 },
      { regionName: '河北', producerCount: 3, disposerCount: 3, wasteCount: 3 }
    ]
  })
}

function mockAllEmpty() {
  getOverview.mockResolvedValue({ data: {} })
  getCityStats.mockResolvedValue({ data: [] })
  getCategoryStats.mockResolvedValue({ data: [] })
  getOrderTrend.mockResolvedValue({ data: [] })
  getRegionStats.mockResolvedValue({ data: [] })
}

async function mountPage() {
  const wrapper = mount(DataDashboard, { global: { plugins: [ElementPlus] } })
  await flushPromises()
  return wrapper
}

/** 找到某个类型的图表（bar / pie / line）的 setOption 入参 */
function optionOf(type) {
  for (const instance of chartInstances) {
    const option = instance.setOption.mock.calls[0]?.[0]
    if (option && option.series && option.series[0].type === type) return option
  }
  return null
}

describe('数据大屏 DataDashboard', () => {
  beforeEach(() => {
    vi.clearAllMocks()
    chartInstances.length = 0
  })

  it('四张指标卡显示后端返回的真实数字（含订单完成率，原缺陷：该字段后端不存在→恒 0.0%）', async () => {
    mockAllSuccess()
    const wrapper = await mountPage()
    const text = wrapper.text()

    expect(text).toContain('8家')
    expect(text).toContain('7家')
    expect(text).toContain('13条')
    // completionRate = 29.63 → 页面显示 29.6%
    expect(text).toContain('29.6%')
    expect(text).not.toContain('0.0%')
  })

  it('城市柱状图用的是接口返回的城市与数量，而不是文件里写死的 13 个城市', async () => {
    mockAllSuccess()
    await mountPage()

    const option = optionOf('bar')
    expect(option).not.toBeNull()
    // 只有 4 个城市有数据 —— 旧实现固定 13 个城市、最高 85
    expect(option.xAxis.data).toEqual(['北京市', '天津市', '石家庄市', '唐山市'])
    expect(option.series[0].data).toEqual([6, 4, 2, 1])
    expect(option.series[0].data).not.toContain(85)
  })

  it('分类饼图过滤掉 0 值分类，只画真实有数据的分类', async () => {
    mockAllSuccess()
    await mountPage()

    const pie = optionOf('pie')
    expect(pie).not.toBeNull()
    expect(pie.series[0].data).toEqual([
      { name: '工业固废', value: 10 },
      { name: '危险废物', value: 2 },
      { name: '建筑垃圾', value: 1 }
    ])
    // 生活垃圾 0 条，不该出现在扇区里
    expect(pie.series[0].data.map((d) => d.name)).not.toContain('生活垃圾')
  })

  it('月度趋势用接口返回的连续月份与两个指标', async () => {
    mockAllSuccess()
    await mountPage()

    const line = optionOf('line')
    expect(line).not.toBeNull()
    expect(line.xAxis.data).toEqual(['2026-06', '2026-07', '2026-09'])
    expect(line.series[0].data).toEqual([25, 0, 2]) // 发布订单
    expect(line.series[1].data).toEqual([8, 0, 0])  // 完成订单
  })

  it('接口全部为空时显示"暂无数据"，且不初始化任何图表（绝不回落成写死的示例数字）', async () => {
    mockAllEmpty()
    const wrapper = await mountPage()
    const text = wrapper.text()

    expect(text).toContain('暂无固废数据')
    expect(text).toContain('暂无分类数据')
    expect(text).toContain('暂无订单数据')
    expect(text).toContain('暂无地区数据')
    // ECharts 在空容器上初始化会得到尺寸异常的画布，因此空数据时不能 init
    expect(chartInstances).toHaveLength(0)
    // 更关键：不能出现任何写死的旧示例数字
    expect(text).not.toContain('85')
  })

  it('单个接口失败不牵连其它图表（各自独立处理，不是 Promise.all）', async () => {
    mockAllSuccess()
    getCityStats.mockRejectedValue(new Error('city api down'))

    const wrapper = await mountPage()
    const text = wrapper.text()

    expect(text).toContain('暂无固废数据')   // 城市图挂了 → 该卡片显示空状态
    expect(text).toContain('29.6%')          // 指标卡照常渲染
    expect(optionOf('pie')).not.toBeNull()   // 其它图表照常初始化
    expect(optionOf('line')).not.toBeNull()
  })
})

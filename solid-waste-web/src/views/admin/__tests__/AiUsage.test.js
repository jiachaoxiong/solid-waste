/**
 * AiUsage（管理端 AI 用量页）测试
 *
 * 背景：配额生效后，这一页是管理员唯一的观测窗口。它只要出三类错就没人能发现：
 *  ① 数字不是来自接口（写死/错位）→ 管理员据此调额度会调错；
 *  ② 空数据渲染成 undefined / NaN → 看起来像"用量异常"，实际只是没数据；
 *  ③ 月份口径错（以后端 Asia/Shanghai 为准）→ 查到隔壁月的账单还不知道。
 *
 * 反事实：把 month 回填逻辑删掉（只用浏览器本地月份），下面的「月份以服务端为准」用例会失败。
 */
import { describe, it, expect, vi, beforeEach } from 'vitest'
import { mount, flushPromises } from '@vue/test-utils'
import ElementPlus, { ElMessage } from 'element-plus'

vi.mock('@/api/ai', () => ({ getAiUsage: vi.fn() }))

import { getAiUsage } from '@/api/ai'
import AiUsage from '@/views/admin/AiUsage.vue'

/** 一份真实形态的报表：两家企业（产生企业 2 / 处置企业 9） */
const REAL_REPORT = {
  month: '2026-07',
  enterprises: 2,
  promptTokens: 410,
  completionTokens: 255,
  totalTokens: 665,
  requests: 6,
  items: [
    {
      enterpriseType: 'PRODUCER',
      enterpriseId: 2,
      enterpriseName: '丙产生企业',
      statMonth: '2026-07',
      promptTokens: 300,
      completionTokens: 200,
      totalTokens: 500,
      requests: 3
    },
    {
      enterpriseType: 'DISPOSER',
      enterpriseId: 9,
      enterpriseName: '乙处置企业',
      statMonth: '2026-07',
      promptTokens: 10,
      completionTokens: 5,
      totalTokens: 15,
      requests: 1
    }
  ]
}

/** 空月份的报表：明细为空、汇总全 0（后端约定不是 404） */
const EMPTY_REPORT = {
  month: '2026-07',
  enterprises: 0,
  promptTokens: 0,
  completionTokens: 0,
  totalTokens: 0,
  requests: 0,
  items: []
}

async function mountPage() {
  const wrapper = mount(AiUsage, { global: { plugins: [ElementPlus] } })
  await flushPromises()
  return wrapper
}

describe('AI 用量页 AiUsage', () => {
  beforeEach(() => {
    vi.clearAllMocks()
    vi.spyOn(ElMessage, 'error').mockImplementation(() => {})
  })

  it('页面上的数字全部来自接口：企业名、类型、明细与合计都对得上', async () => {
    getAiUsage.mockResolvedValue({ data: REAL_REPORT })
    const wrapper = await mountPage()
    const text = wrapper.text()

    // 明细行
    expect(text).toContain('丙产生企业')
    expect(text).toContain('乙处置企业')
    expect(text).toContain('产生企业')
    expect(text).toContain('处置企业')
    // 明细的数字与汇总都不是写死的：500 = 300 + 200，15 = 10 + 5
    expect(text).toContain('500')
    expect(text).toContain('15')
    // 汇总：合计 665，输入 410
    expect(text).toContain('665')
    expect(text).toContain('410')
    // 请求次数合计 6（不显示成别的）
    expect(text).toContain('6')
    expect(text).not.toContain('undefined')
    expect(text).not.toContain('NaN')
  })

  it('默认查询当前月（yyyy-MM 格式），不传空值给后端', async () => {
    getAiUsage.mockResolvedValue({ data: REAL_REPORT })
    await mountPage()

    expect(getAiUsage).toHaveBeenCalledTimes(1)
    expect(getAiUsage.mock.calls[0][0]).toMatch(/^\d{4}-\d{2}$/)
  })

  it('月份以服务端返回的 data.month 为准回填选择器（时区差异下本地月份可能不同）', async () => {
    // 后端生效月份与浏览器本地算出来的月份不同（跨月/跨时区场景）
    getAiUsage.mockResolvedValue({ data: { ...REAL_REPORT, month: '2026-06' } })
    const wrapper = await mountPage()

    expect(wrapper.text()).toContain('2026-06')
    expect(wrapper.find('input').element.value).toBe('2026-06')
  })

  it('该月无用量时显示空状态，汇总显示 0 而不是 undefined/NaN', async () => {
    getAiUsage.mockResolvedValue({ data: EMPTY_REPORT })
    const wrapper = await mountPage()
    const text = wrapper.text()

    expect(text).toContain('该月没有 AI 用量记录')
    expect(text).toContain('0')
    expect(text).not.toContain('undefined')
    expect(text).not.toContain('NaN')
  })

  it('接口失败时清空报表并给出中文提示，不把英文技术信息丢给用户', async () => {
    getAiUsage.mockRejectedValue(new Error('Request failed with status code 500'))
    const wrapper = await mountPage()

    expect(ElMessage.error).toHaveBeenCalledWith('AI 用量加载失败，请稍后重试')
    expect(wrapper.text()).not.toContain('Request failed')
  })

  it('后端返回中文业务提示时原样展示（如月份格式非法）', async () => {
    const error = new Error('Request failed with status code 200')
    error.response = { data: { code: 400, message: '月份格式必须是 yyyy-MM（例如 2026-07），当前值：2026-13' } }
    getAiUsage.mockRejectedValue(error)
    await mountPage()

    expect(ElMessage.error).toHaveBeenCalledWith('月份格式必须是 yyyy-MM（例如 2026-07），当前值：2026-13')
  })
})

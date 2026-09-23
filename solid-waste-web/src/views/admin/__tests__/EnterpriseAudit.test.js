/**
 * EnterpriseAudit.vue 组件测试 —— 守护「审核时必须回传企业类型」这一契约
 *
 * 背景（真实缺陷，2026-09-23 修复）：
 * 产生企业与处置企业分属两张表、主键各自自增，合并列表里会出现
 * id 相同、仅 type 不同的两条记录（实测种子数据：6/6 全部冲突）。
 *
 * 修复前本组件的写法是 `approveEnterprise(row.id)` —— 手上明明有 row.type，
 * 却只把 id 传给了接口，后端的"先查产生企业"逻辑于是把处置企业的审核
 * 落到了同 id 的产生企业头上（一个从未被审核的企业被置为已通过）。
 *
 * 因此本测试断言的是：点击处置企业那一行的「通过」时，
 * 传给接口的第一个参数必须是该行的 type，而不是被丢掉。
 */
import { describe, it, expect, vi, beforeEach } from 'vitest'
import { mount, flushPromises } from '@vue/test-utils'
import ElementPlus from 'element-plus'

/** 审核相关的两个交互函数需要打桩：真实实现会弹出交互式对话框并阻塞 */
vi.mock('element-plus', async (importOriginal) => {
  const actual = await importOriginal()
  return {
    ...actual,
    ElMessage: { success: vi.fn(), warning: vi.fn(), error: vi.fn() },
    ElMessageBox: { confirm: vi.fn(() => Promise.resolve()) }
  }
})

/** 打桩 admin API：只关心调用参数，不发起真实请求 */
vi.mock('@/api/admin', () => ({
  getEnterpriseAuditList: vi.fn(),
  approveEnterprise: vi.fn(() => Promise.resolve({})),
  rejectEnterprise: vi.fn(() => Promise.resolve({}))
}))

import { ElMessageBox } from 'element-plus'
import { getEnterpriseAuditList, approveEnterprise, rejectEnterprise } from '@/api/admin'
import EnterpriseAudit from '@/views/admin/EnterpriseAudit.vue'

/** 处置企业行：id=3 与产生企业 id=3 冲突，这是最典型的危险场景 */
const disposerRow = {
  id: 3,
  type: 'DISPOSER',
  name: '北京绿源环保处置有限公司',
  creditCode: '91110000MA87654321',
  city: '北京市',
  contactPerson: '李四',
  contactPhone: '13900139000',
  auditStatus: 0,
  registerTime: '2025-06-01 10:00:00'
}

/** 产生企业行：同样是 id=3 */
const producerRow = {
  id: 3,
  type: 'PRODUCER',
  name: '北京化工有限公司',
  creditCode: '91110000MA12345678',
  city: '北京市',
  contactPerson: '张三',
  contactPhone: '13800138000',
  auditStatus: 0,
  registerTime: '2025-01-01 10:00:00'
}

/**
 * 挂载组件并等待 onMounted 里的列表加载完成
 */
async function mountAudit(records) {
  getEnterpriseAuditList.mockResolvedValue({ data: { records, total: records.length } })
  const wrapper = mount(EnterpriseAudit, {
    global: { plugins: [ElementPlus] }
  })
  await flushPromises()
  return wrapper
}

/**
 * 按按钮文案找到「通过 / 驳回」按钮并点击
 * <p>
 * el-table 用插槽渲染操作列，这里按可见文本定位，避免依赖内部 DOM 结构。
 */
async function clickButtonByText(wrapper, text) {
  const buttons = wrapper.findAll('button').filter((b) => b.text().trim() === text)
  expect(buttons.length, `应能找到文案为「${text}」的按钮`).toBeGreaterThan(0)
  await buttons[0].trigger('click')
  await flushPromises()
}

describe('EnterpriseAudit 企业审核页', () => {
  beforeEach(() => {
    vi.clearAllMocks()
  })

  it('点击处置企业的「通过」时应把 type=DISPOSER 一并传给接口', async () => {
    const wrapper = await mountAudit([disposerRow])

    await clickButtonByText(wrapper, '通过')

    expect(ElMessageBox.confirm).toHaveBeenCalled()
    expect(approveEnterprise).toHaveBeenCalledTimes(1)
    // 关键断言：第一个参数是类型，第二个才是 id
    expect(approveEnterprise).toHaveBeenCalledWith('DISPOSER', 3)
  })

  it('点击产生企业的「通过」时应传 type=PRODUCER', async () => {
    const wrapper = await mountAudit([producerRow])

    await clickButtonByText(wrapper, '通过')

    expect(approveEnterprise).toHaveBeenCalledWith('PRODUCER', 3)
  })

  it('id 冲突的两行并存时，各自点「通过」应分别带上自己的类型', async () => {
    // 同一页里同时出现 id=3 的处置企业与产生企业，这正是修复前会审错对象的场景
    const wrapper = await mountAudit([disposerRow, producerRow])

    const approveButtons = wrapper.findAll('button').filter((b) => b.text().trim() === '通过')
    expect(approveButtons).toHaveLength(2)

    // 第一行是处置企业
    await approveButtons[0].trigger('click')
    await flushPromises()
    expect(approveEnterprise).toHaveBeenLastCalledWith('DISPOSER', 3)

    // 第二行是产生企业
    const approveButtons2 = wrapper.findAll('button').filter((b) => b.text().trim() === '通过')
    await approveButtons2[1].trigger('click')
    await flushPromises()
    expect(approveEnterprise).toHaveBeenLastCalledWith('PRODUCER', 3)

    // 两次调用都带上了正确的类型，而不是两次都只传 3
    expect(approveEnterprise).toHaveBeenCalledTimes(2)
  })

  it('填写驳回原因并确认时，应把 type 与 id 一起传给驳回接口', async () => {
    const wrapper = await mountAudit([disposerRow])

    await clickButtonByText(wrapper, '驳回')

    // 驳回原因弹窗已打开，填入原因后点击「确认驳回」
    const textarea = wrapper.find('textarea')
    expect(textarea.exists()).toBe(true)
    await textarea.setValue('资质不符合要求')

    await clickButtonByText(wrapper, '确认驳回')

    expect(rejectEnterprise).toHaveBeenCalledTimes(1)
    expect(rejectEnterprise).toHaveBeenCalledWith('DISPOSER', 3, '资质不符合要求')
  })

  it('驳回原因为空时应提示且不调用接口', async () => {
    const wrapper = await mountAudit([disposerRow])

    await clickButtonByText(wrapper, '驳回')
    await clickButtonByText(wrapper, '确认驳回')

    expect(rejectEnterprise).not.toHaveBeenCalled()
  })
})

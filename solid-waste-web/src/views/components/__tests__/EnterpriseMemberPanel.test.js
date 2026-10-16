/**
 * EnterpriseMemberPanel（企业成员与记忆转交面板）测试
 *
 * 背景：这一页是企业管理员**唯一**的人员与记忆管理入口，它出错的方式都很隐蔽：
 *  ① 归属账号（owner 合成行）被停用 → 企业变成没有管理员，成员与记忆再也无人可管；
 *  ② 添加成员时把 userId 或错误角色发出去 → 服务端拒绝、管理员却看不出哪里错了；
 *  ③ 转交 `movedMessages = 0` 被当成失败提示 → 用户以为没转成功，反复重试；
 *  ④ 英文技术文案（"Request failed with status code 500"）直接糊到用户脸上。
 *
 * 反事实：把模板里 owner 行的 `disabled` 去掉，第 1 个用例立即失败；
 *         把 `moved === 0` 的分支删掉，第 4 个用例的"没有历史记忆"断言失败。
 */
import { describe, it, expect, vi, beforeEach } from 'vitest'
import { mount, flushPromises } from '@vue/test-utils'
import ElementPlus, { ElMessage, ElMessageBox } from 'element-plus'

vi.mock('@/api/enterpriseMember', () => ({
  getEnterpriseMembers: vi.fn(),
  addEnterpriseMember: vi.fn(),
  disableEnterpriseMember: vi.fn()
}))
vi.mock('@/api/ai', () => ({
  handoverMemory: vi.fn()
}))

import {
  getEnterpriseMembers,
  addEnterpriseMember,
  disableEnterpriseMember
} from '@/api/enterpriseMember'
import { handoverMemory } from '@/api/ai'
import EnterpriseMemberPanel from '@/views/components/EnterpriseMemberPanel.vue'

/** 企业归属账号：成员表里没有它的行，id 为 null、owner 为 true（后端合成） */
const OWNER = {
  id: null,
  userId: 11,
  username: 'qiye_owner',
  memberRole: 'ADMIN',
  status: 1,
  owner: true,
  createTime: null
}

/** 正常员工 */
const STAFF = {
  id: 5,
  userId: 22,
  username: 'zhangsan',
  memberRole: 'STAFF',
  status: 1,
  owner: false,
  createTime: '2026-10-16T20:00:00'
}

/** 已停用员工：仍要显示（灰 tag），且不能再次点停用 */
const DISABLED_STAFF = {
  id: 6,
  userId: 33,
  username: 'lisi',
  memberRole: 'STAFF',
  status: 0,
  owner: false,
  createTime: '2026-09-01T10:00:00'
}

/** 挂载面板并等待首次加载完成 */
async function mountPanel(list = [OWNER, STAFF, DISABLED_STAFF]) {
  getEnterpriseMembers.mockResolvedValue({ data: list })
  const wrapper = mount(EnterpriseMemberPanel, {
    global: { plugins: [ElementPlus] }
  })
  await flushPromises()
  return wrapper
}

/**
 * 取两个转交下拉框
 *
 * 刻意按 `data-test` 定位而不是 `findAllComponents({ name: 'ElSelect' })[0]`：
 * 添加成员表单里也有一个 el-select，按序号取会在模板顺序调整后悄悄选错控件
 * （测试仍然"通过"，但验的是另一个下拉框）。
 */
function handoverSelects(wrapper) {
  return {
    from: wrapper.findComponent('[data-test="from-select"]'),
    to: wrapper.findComponent('[data-test="to-select"]')
  }
}

describe('企业成员与记忆转交 EnterpriseMemberPanel', () => {
  beforeEach(() => {
    vi.clearAllMocks()
    vi.spyOn(ElMessage, 'error').mockImplementation(() => {})
    vi.spyOn(ElMessage, 'success').mockImplementation(() => {})
    vi.spyOn(ElMessage, 'warning').mockImplementation(() => {})
    vi.spyOn(ElMessageBox, 'confirm').mockResolvedValue('confirm')
  })

  it('成员列表按接口渲染：角色/状态中文化，归属账号一行不可停用', async () => {
    const wrapper = await mountPanel()
    const text = wrapper.text()

    // 三个账号都在（含已停用的人：不显示会让管理员以为"这个人消失了"）
    expect(text).toContain('qiye_owner')
    expect(text).toContain('zhangsan')
    expect(text).toContain('lisi')
    expect(text).toContain('归属账号')
    expect(text).toContain('管理员')
    expect(text).toContain('员工')
    expect(text).toContain('正常')
    expect(text).toContain('已停用')
    expect(text).not.toContain('undefined')
    expect(text).not.toContain('NaN')

    // 停用按钮：owner 行禁用、已停用行禁用、在职员工可点
    const buttons = wrapper.findAll('[data-test="disable-btn"]')
    expect(buttons).toHaveLength(3)
    expect(buttons[0].attributes('disabled')).toBeDefined()
    expect(buttons[1].attributes('disabled')).toBeUndefined()
    expect(buttons[2].attributes('disabled')).toBeDefined()
    // 归属账号的禁用原因要写在界面上（tooltip 内容），而不是让按钮凭空是灰的。
    // 断言 tooltip 的 content 属性而不是 wrapper.text()：Element Plus 的 tooltip
    // 内容是**懒渲染**的（未 hover 时不在 DOM 里），断言文本会得到一个假失败。
    const tooltip = wrapper.findComponent({ name: 'ElTooltip' })
    expect(tooltip.exists()).toBe(true)
    expect(tooltip.props('content')).toBe('企业归属账号不可移除')
  })

  it('添加成员只发 username + memberRole（不带企业ID/userId），成功后刷新列表', async () => {
    const wrapper = await mountPanel()
    addEnterpriseMember.mockResolvedValue({ data: STAFF })

    // 首尾空格由前端裁掉：用户名带空格必然查不到人，没必要浪费一次往返
    await wrapper.find('[data-test="username-input"]').setValue('  zhangsan  ')
    await wrapper.find('[data-test="add-btn"]').trigger('click')
    await flushPromises()

    expect(addEnterpriseMember).toHaveBeenCalledWith({ username: 'zhangsan', memberRole: 'STAFF' })
    expect(ElMessage.success).toHaveBeenCalledWith('成员添加成功')
    // 刷新：1 次是挂载、1 次是添加成功之后
    expect(getEnterpriseMembers).toHaveBeenCalledTimes(2)
  })

  it('停用成员：二次确认后按 userId 调用 DELETE 并刷新；取消则不请求', async () => {
    const wrapper = await mountPanel()
    disableEnterpriseMember.mockResolvedValue({ data: null })

    // 第二个按钮 = 在职员工 zhangsan（userId 22）
    await wrapper.findAll('[data-test="disable-btn"]')[1].trigger('click')
    await flushPromises()

    expect(ElMessageBox.confirm).toHaveBeenCalled()
    expect(disableEnterpriseMember).toHaveBeenCalledWith(22)
    expect(getEnterpriseMembers).toHaveBeenCalledTimes(2)

    // 取消：不能发出请求（当前没有"启用"接口，误停用只能人工回滚）
    vi.clearAllMocks()
    ElMessageBox.confirm.mockRejectedValue('cancel')
    await wrapper.findAll('[data-test="disable-btn"]')[1].trigger('click')
    await flushPromises()
    expect(disableEnterpriseMember).not.toHaveBeenCalled()
  })

  it('转交记忆：发出双方 userId，成功后提示条数；movedMessages=0 也提示成功', async () => {
    const wrapper = await mountPanel()
    handoverMemory.mockResolvedValue({
      data: { fromUserId: 22, toUserId: 11, movedMessages: 3 }
    })

    const { from, to } = handoverSelects(wrapper)
    await from.setValue(22)
    await to.setValue(11)
    await wrapper.find('[data-test="handover-btn"]').trigger('click')
    await flushPromises()

    expect(handoverMemory).toHaveBeenCalledWith({ fromUserId: 22, toUserId: 11 })
    expect(ElMessage.success).toHaveBeenCalledWith('已转交 3 条记忆')

    // 0 条是成功（交出方本来就没有记忆），必须有独立文案，否则用户以为失败了
    vi.clearAllMocks()
    ElMessageBox.confirm.mockResolvedValue('confirm')
    handoverMemory.mockResolvedValue({ data: { fromUserId: 22, toUserId: 11, movedMessages: 0 } })
    const second = handoverSelects(wrapper)
    await second.from.setValue(22)
    await second.to.setValue(11)
    await wrapper.find('[data-test="handover-btn"]').trigger('click')
    await flushPromises()
    expect(ElMessage.success).toHaveBeenCalledWith('该账号没有历史记忆，已记录本次转交')
  })

  it('未选择双方时不发请求，给出中文提示', async () => {
    const wrapper = await mountPanel()

    await wrapper.find('[data-test="handover-btn"]').trigger('click')
    await flushPromises()

    expect(handoverMemory).not.toHaveBeenCalled()
    expect(ElMessage.warning).toHaveBeenCalledWith('请选择交出方与接收方')
  })

  it('后端中文业务提示原样展示；英文技术信息换成中文兜底', async () => {
    const wrapper = await mountPanel()

    // 中文业务提示（如权限不足：只有企业管理员可以管理成员）必须原样展示
    const bizError = new Error('Request failed with status code 200')
    bizError.response = { data: { code: 403, message: '只有企业管理员可以管理成员' } }
    addEnterpriseMember.mockRejectedValue(bizError)
    await wrapper.find('[data-test="username-input"]').setValue('zhangsan')
    await wrapper.find('[data-test="add-btn"]').trigger('click')
    await flushPromises()
    expect(ElMessage.error).toHaveBeenCalledWith('只有企业管理员可以管理成员')

    // 英文技术文案一律兜底，不能糊到用户脸上
    vi.clearAllMocks()
    addEnterpriseMember.mockRejectedValue(new Error('Request failed with status code 500'))
    await wrapper.find('[data-test="add-btn"]').trigger('click')
    await flushPromises()
    expect(ElMessage.error).toHaveBeenCalledWith('添加成员失败，请稍后重试')
    expect(wrapper.text()).not.toContain('Request failed')
  })

  it('员工账号（业务码 403）不弹报错：收起整块功能并说明原因', async () => {
    // 员工账号登进「企业信息」页也会挂载本面板，后端按权限拒绝
    const denied = new Error('Request failed with status code 200')
    denied.response = { data: { code: 403, message: '只有企业管理员可以管理成员' } }
    getEnterpriseMembers.mockRejectedValue(denied)

    const wrapper = mount(EnterpriseMemberPanel, { global: { plugins: [ElementPlus] } })
    await flushPromises()

    // 权限结论不是故障：不能弹红色报错让员工以为系统坏了
    expect(ElMessage.error).not.toHaveBeenCalled()
    expect(wrapper.find('[data-test="forbidden-hint"]').exists()).toBe(true)
    // 功能整块收起：不展示"点了会被拒"的按钮
    expect(wrapper.find('[data-test="member-table"]').exists()).toBe(false)
    expect(wrapper.find('[data-test="handover-btn"]').exists()).toBe(false)
    expect(wrapper.text()).toContain('仅企业管理员')
  })
})

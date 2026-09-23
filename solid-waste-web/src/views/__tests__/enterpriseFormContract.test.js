/**
 * 企业信息表单 ↔ 后端 DTO 的**契约测试**
 *
 * 背景（真实缺陷，2026-09-23 修复）：
 * 「企业信息」页面的表单字段名与后端 DTO 对不上，而且**不会报任何错** ——
 * 请求体是按字段名反序列化的，名字不匹配的字段只会安静地变成 null（或被丢弃）。
 * 实际后果：
 *   - `form.name`           vs DTO `enterpriseName`   → 保存必定 400「企业名称不能为空」，且回填失效
 *   - `form.wasteTypes`     vs DTO `disposalTypes`    → 选了也不落库
 *   - `form.annualCapacity` vs DTO `disposalCapacity` → 写了也被清空（DTO 上是 @NotNull）
 * 产生端与处置端两个页面都因此**完全无法保存**。
 *
 * 该缺陷在真实使用中有两种表现，都值得知道：
 *   1. **首次完善资料**（库中还没有企业记录）→ 表单加载不到数据，用户全手填；
 *      payload 里只有 `name`，后端收到 `enterpriseName = null` → **必定 400「企业名称不能为空」**。
 *      这正是用户截图里看到的现象。
 *   2. **已有企业记录** → `Object.assign(form, res.data)` 会把 `enterpriseName` 这个键
 *      塞进表单对象，于是 payload 里"碰巧"也有 `enterpriseName`，保存会成功，
 *      但值是**库里的旧值**，用户对企业名称的修改被静默忽略。
 *      第 2 种更隐蔽，所以下面专门有一条"改了名称后发出去的是新值"的用例。
 *
 * 本测试的做法：**直接从 Java DTO 源码里解析字段名**（而不是在前端再抄一份），
 * 然后真实挂载表单、点击保存、抓取实际发出的 payload 做断言。这样：
 *   1. 后端加/改字段时测试自动跟着变，不存在"两边各维护一份常量"的漂移；
 *   2. 前端字段名写错时测试立即失败 —— 这正是当初没有任何测试守住的那一环。
 */
import { describe, it, expect, vi, beforeEach } from 'vitest'
import { readFileSync } from 'node:fs'
import { fileURLToPath } from 'node:url'
import { mount, flushPromises } from '@vue/test-utils'
import { createPinia, setActivePinia } from 'pinia'
import ElementPlus from 'element-plus'

/** ElMessage 需要打桩，否则保存成功后会真的去渲染消息组件 */
vi.mock('element-plus', async (importOriginal) => {
  const actual = await importOriginal()
  return {
    ...actual,
    ElMessage: { success: vi.fn(), warning: vi.fn(), error: vi.fn() }
  }
})

/** 两个页面的 API 都要打桩：本测试只关心"发出去的 payload 长什么样" */
vi.mock('@/api/producer', () => ({
  getEnterpriseInfo: vi.fn(),
  updateEnterprise: vi.fn(() => Promise.resolve({}))
}))
vi.mock('@/api/disposer', () => ({
  getEnterpriseInfo: vi.fn(),
  updateEnterprise: vi.fn(() => Promise.resolve({}))
}))

import { getEnterpriseInfo as getProducerInfo, updateEnterprise as updateProducer } from '@/api/producer'
import { getEnterpriseInfo as getDisposerInfo, updateEnterprise as updateDisposer } from '@/api/disposer'
import ProducerMyEnterprise from '@/views/producer/MyEnterprise.vue'
import DisposerMyEnterprise from '@/views/disposer/MyEnterprise.vue'

const DTO_DIR = '../../../../solid-waste-enterprise/src/main/java/com/solidwaste/enterprise/dto/'

/**
 * 从 Java DTO 源码解析出字段清单
 *
 * 先把块注释/行注释剥掉，避免注释里出现的示例字段名干扰解析
 * （例如 disposalTypes 的注释里就提到过 wasteTypes 这个名字）。
 *
 * @param {string} fileName DTO 文件名
 * @returns {{all: string[], required: string[]}} all=全部字段名；required=带 @NotBlank/@NotNull 的字段名
 */
function parseDtoFields(fileName) {
  const path = fileURLToPath(new URL(DTO_DIR + fileName, import.meta.url))
  const code = readFileSync(path, 'utf8')
    .replace(/\/\*[\s\S]*?\*\//g, '')   // 块注释
    .replace(/\/\/.*$/gm, '')           // 行注释

  // DTO 里所有字段都是 "private 类型 名称;" 这种简单形式（无泛型、无多变量声明）
  const all = [...code.matchAll(/\bprivate\s+\S+\s+(\w+)\s*;/g)].map((m) => m[1])
  const required = [
    ...code.matchAll(/@(?:NotBlank|NotNull)\b(?:\([^)]*\))?\s*private\s+\S+\s+(\w+)\s*;/g)
  ].map((m) => m[1])

  return { all, required }
}

const producerDto = parseDtoFields('ProducerEnterpriseDTO.java')
const disposerDto = parseDtoFields('DisposerEnterpriseDTO.java')

/** 页面挂载 + 等待 onMounted 里的列表加载完成 */
async function mountForm(component, getInfo, responseData) {
  getInfo.mockResolvedValue({ data: responseData })
  const wrapper = mount(component, { global: { plugins: [ElementPlus] } })
  await flushPromises()
  return wrapper
}

/** 点击文案为「保存信息」的按钮 */
async function clickSave(wrapper) {
  const btn = wrapper.findAll('button').filter((b) => b.text().trim() === '保存信息')
  expect(btn.length, '应能找到「保存信息」按钮').toBeGreaterThan(0)
  await btn[0].trigger('click')
  await flushPromises()
}

/** 取出本次保存实际发出的 payload（即 updateEnterprise 的第二个参数） */
function capturedPayload(mockFn) {
  expect(mockFn).toHaveBeenCalledTimes(1)
  return mockFn.mock.calls[0][1]
}

/**
 * 让表单只声明、不被服务端字段"污染"的最小响应
 *
 * 保存成功后 payload 里会混入 `Object.assign(form, res.data)` 带进来的服务端字段
 * （id/status/createTime 等，DTO 刻意不含它们）。若只关心"表单自己声明了哪些字段"，
 * 就让后端只返回三个必填项 —— 这样 payload 的键集合恰好等于表单声明的键集合。
 */
const MINIMAL_REQUIRED = { enterpriseName: '甲企业', city: '北京市', contactPhone: '13900000000' }

describe('企业信息表单与后端 DTO 的字段契约', () => {
  beforeEach(() => {
    vi.clearAllMocks()
    setActivePinia(createPinia())
  })

  describe('DTO 解析器自身的健壮性', () => {
    it('能从 Java 源码解析出字段，且必填字段识别正确', () => {
      // 先守住解析器：一旦 DTO 被重构成解析器认不出的写法，这里先失败，
      // 而不是让下面的契约断言"因为解析不到字段所以空跑通过"
      expect(producerDto.all.length).toBeGreaterThan(5)
      expect(disposerDto.all.length).toBeGreaterThan(5)
      expect(producerDto.required).toEqual(
        expect.arrayContaining(['enterpriseName', 'contactPerson', 'contactPhone'])
      )
      expect(disposerDto.required).toEqual(
        expect.arrayContaining(['enterpriseName', 'contactPerson', 'contactPhone', 'disposalCapacity'])
      )
    })
  })

  describe('产生企业端 MyEnterprise.vue', () => {
    /** 模拟后端 GET /api/producer/enterprise/info 的真实返回（字段名取自实体） */
    const producerInfo = {
      id: 1,
      userId: 100,
      enterpriseName: '北京建筑集团',
      creditCode: '987645674657891',
      industryType: '钢铁冶炼',
      province: '北京市',
      city: '北京市',
      address: '北京市海淀区',
      contactPerson: '贾先生',
      contactPhone: '18345674536',
      status: 1,
      auditStatus: 1,
      createTime: '2025-01-01 10:00:00'
    }

    it('回填必须生效：加载后「企业名称」输入框要有值', async () => {
      const wrapper = await mountForm(ProducerMyEnterprise, getProducerInfo, producerInfo)

      const nameInput = wrapper.find('input[placeholder="请输入企业名称"]')
      expect(nameInput.exists()).toBe(true)
      // 原缺陷：表单字段叫 name，后端返回的是 enterpriseName，这里恒为空
      expect(nameInput.element.value).toBe('北京建筑集团')
    })

    it('改了企业名称后，发出去的必须是用户填的那个名字', async () => {
      // 这条专门守住"静默失败"：旧实现里 res.data 的 enterpriseName 会被 Object.assign
      // 塞进表单对象，于是 payload 里恰好也有一个 enterpriseName（值是<b>旧值</b>），
      // 表面上"必填字段都在"，实际上用户的修改被完全忽略 —— 只看"字段存不存在"是抓不到的。
      const wrapper = await mountForm(ProducerMyEnterprise, getProducerInfo, producerInfo)
      const nameInput = wrapper.find('input[placeholder="请输入企业名称"]')
      await nameInput.setValue('北京建筑集团（更名）')

      await clickSave(wrapper)

      const payload = capturedPayload(updateProducer)
      expect(payload.enterpriseName).toBe('北京建筑集团（更名）')
    })

    it('保存时所有必填字段都要按后端字段名发出去（原缺陷：只发了 name）', async () => {
      const wrapper = await mountForm(ProducerMyEnterprise, getProducerInfo, producerInfo)
      await clickSave(wrapper)

      const payload = capturedPayload(updateProducer)
      for (const field of producerDto.required) {
        expect(payload[field], `必填字段 ${field} 必须出现在请求体中且非空`).toBeTruthy()
      }
      expect(payload.enterpriseName).toBe('北京建筑集团')
    })

    it('表单声明的字段名都必须能在 DTO 里找到（description 为待决策项）', async () => {
      const wrapper = await mountForm(ProducerMyEnterprise, getProducerInfo, MINIMAL_REQUIRED)
      await clickSave(wrapper)

      const payload = capturedPayload(updateProducer)
      // description（企业简介）后端既无字段也无列，属待决策项；解决后应从白名单移除
      const pendingDecision = ['description']
      const unknown = Object.keys(payload).filter(
        (k) => !producerDto.all.includes(k) && !pendingDecision.includes(k)
      )
      expect(unknown, `这些字段后端不认识、会被静默丢弃：${unknown.join(', ')}`).toEqual([])
    })
  })

  describe('处置企业端 MyEnterprise.vue', () => {
    /** 模拟后端返回：disposalTypes 是 JSON 数组字符串（与列注释和存量数据一致） */
    const disposerInfo = {
      id: 3,
      userId: 200,
      enterpriseName: '天津泰达环保有限公司',
      creditCode: '91110000MA87654321',
      province: '天津市',
      city: '天津市',
      address: '天津市滨海新区',
      contactPerson: '李四',
      contactPhone: '13900139000',
      disposalTypes: '["工业固废","粉煤灰"]',
      disposalCapacity: 500000,
      status: 1,
      auditStatus: 1
    }

    it('保存时所有必填字段都要发出去（含 @NotNull 的 disposalCapacity）', async () => {
      const wrapper = await mountForm(DisposerMyEnterprise, getDisposerInfo, disposerInfo)
      await clickSave(wrapper)

      const payload = capturedPayload(updateDisposer)
      for (const field of disposerDto.required) {
        expect(payload[field], `必填字段 ${field} 必须出现在请求体中且非空`).toBeTruthy()
      }
      // 原缺陷：发的是 annualCapacity，后端收到 disposalCapacity = null → @NotNull 失败
      expect(payload.disposalCapacity).toBe(500000)
    })

    it('改了企业名称后，发出去的必须是用户填的那个名字', async () => {
      const wrapper = await mountForm(DisposerMyEnterprise, getDisposerInfo, disposerInfo)
      const nameInput = wrapper.find('input[placeholder="请输入企业名称"]')
      await nameInput.setValue('天津泰达环保（更名）')

      await clickSave(wrapper)

      const payload = capturedPayload(updateDisposer)
      expect(payload.enterpriseName).toBe('天津泰达环保（更名）')
    })

    it('disposalTypes 要按 JSON 解析：多选框里应是干净的分类名', async () => {
      const wrapper = await mountForm(DisposerMyEnterprise, getDisposerInfo, disposerInfo)

      // 注意：这里断言的是**渲染出来的选项标签**，而不是 payload。
      // 因为 '["工业固废","粉煤灰"]'.split(',').join(',') 恰好能还原成原串，
      // 只看 payload 是抓不到 split(',') 这个错误的 —— 真正坏掉的是界面：
      // 标签会变成 '["工业固废"' 和 '"粉煤灰"]' 这种带 JSON 标点的垃圾值，
      // 而且它们匹配不上任何 el-option，用户再一动选择就会把脏值写回库里。
      const tagTexts = wrapper.findAll('.el-tag').map((t) => t.text())
      expect(tagTexts).toEqual(expect.arrayContaining(['工业固废', '粉煤灰']))
      for (const text of tagTexts) {
        expect(text, `选项标签不该带 JSON 标点：${text}`).not.toMatch(/[[\]"]/)
      }

      await clickSave(wrapper)
      const payload = capturedPayload(updateDisposer)
      // 回写时与数据库既有格式一致：JSON 数组
      expect(JSON.parse(payload.disposalTypes)).toEqual(['工业固废', '粉煤灰'])
    })

    it('兼容逗号分隔的历史写法', async () => {
      const legacy = { ...disposerInfo, disposalTypes: '工业固废,危险废物' }
      const wrapper = await mountForm(DisposerMyEnterprise, getDisposerInfo, legacy)
      await clickSave(wrapper)

      const payload = capturedPayload(updateDisposer)
      expect(JSON.parse(payload.disposalTypes)).toEqual(['工业固废', '危险废物'])
    })

    it('表单声明的字段名都必须能在 DTO 里找到（description/disposalMethod 为待决策项）', async () => {
      const wrapper = await mountForm(DisposerMyEnterprise, getDisposerInfo, MINIMAL_REQUIRED)
      await clickSave(wrapper)

      const payload = capturedPayload(updateDisposer)
      // 这两个后端都没有对应字段/列，属待决策项（见账本）；解决后应从白名单移除
      const pendingDecision = ['description', 'disposalMethod']
      const unknown = Object.keys(payload).filter(
        (k) => !disposerDto.all.includes(k) && !pendingDecision.includes(k)
      )
      expect(unknown, `这些字段后端不认识、会被静默丢弃：${unknown.join(', ')}`).toEqual([])
    })
  })
})

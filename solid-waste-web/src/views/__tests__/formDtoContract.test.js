/**
 * 表单 ↔ 后端 DTO 的**契约测试**（覆盖「企业信息」与「提交处置方案」两类表单）
 *
 * 背景（同一类缺陷已出现 **3 次**，2026-09-23 集中修复）：
 * 请求体按字段名反序列化，键名不匹配**不会报任何错**，字段只会安静地变成 null 或被丢弃。
 *   - 「企业信息」（产生端/处置端）：`form.name` / `wasteTypes` / `annualCapacity`
 *     vs DTO `enterpriseName` / `disposalTypes` / `disposalCapacity`
 *     → 保存必定 400「企业名称不能为空」，且回填失效
 *   - 「提交处置方案」：`form.capacity` / `price` vs DTO `agreedQuantity` / `quotedPrice`
 *     → **明明填了数字，却一直提示「处置量不能为空」**，方案永远提交不了
 * 三处页面都因此完全不可用。
 *
 * 「企业信息」那类缺陷在真实使用中还有两种不同表现，都值得知道：
 *   1. **首次完善资料**（库中还没有企业记录）→ 表单加载不到数据、用户全手填，
 *      payload 里只有 `name`，后端收到 `enterpriseName = null` → **必定 400**。
 *   2. **已有企业记录** → `Object.assign(form, res.data)` 会把 `enterpriseName` 这个键
 *      塞进表单对象，payload 里"碰巧"也有它，保存会成功，但值是**库里的旧值**，
 *      用户对企业名称的修改被静默忽略。第 2 种更隐蔽，所以下面专门有一条
 *      "改了名称后发出去的是新值"的用例。
 *
 * 本测试的做法：**直接从 Java DTO 源码里解析字段名**（而不是在前端再抄一份），
 * 然后真实挂载表单、点击保存/提交、抓取实际发出的 payload 做断言。这样：
 *   1. 后端加/改字段时测试自动跟着变，不存在"两边各维护一份常量"的漂移；
 *   2. 前端字段名写错时测试立即失败 —— 这正是当初没有任何测试守住的那一环。
 *
 * 新增表单时请照最后一节的样子补一个 describe 块，不要只改代码不补契约。
 */
import { describe, it, expect, vi, beforeEach } from 'vitest'
import { readFileSync } from 'node:fs'
import { fileURLToPath } from 'node:url'
import { mount, flushPromises } from '@vue/test-utils'
import { createPinia, setActivePinia } from 'pinia'
import ElementPlus from 'element-plus'
import { createRouter, createMemoryHistory } from 'vue-router'

/** ElMessage 需要打桩，否则保存成功后会真的去渲染消息组件 */
vi.mock('element-plus', async (importOriginal) => {
  const actual = await importOriginal()
  return {
    ...actual,
    ElMessage: { success: vi.fn(), warning: vi.fn(), error: vi.fn() }
  }
})

/** 各页面用到的 API 全部打桩：本测试只关心"发出去的 payload 长什么样" */
vi.mock('@/api/producer', () => ({
  getEnterpriseInfo: vi.fn(),
  updateEnterprise: vi.fn(() => Promise.resolve({})),
  getMyWaste: vi.fn(() => Promise.resolve({ data: { records: [], total: 0 } })),
  updateWaste: vi.fn(() => Promise.resolve({})),
  publishWaste: vi.fn(() => Promise.resolve({})),
  offlineWaste: vi.fn(() => Promise.resolve({}))
}))
vi.mock('@/api/disposer', () => ({
  getEnterpriseInfo: vi.fn(),
  updateEnterprise: vi.fn(() => Promise.resolve({})),
  submitPlan: vi.fn(() => Promise.resolve({})),
  getProducts: vi.fn(() => Promise.resolve({ data: [] })),
  addProduct: vi.fn(() => Promise.resolve({})),
  updateProduct: vi.fn(() => Promise.resolve({})),
  deleteProduct: vi.fn(() => Promise.resolve({}))
}))
vi.mock('@/api/public', () => ({
  getWasteDetail: vi.fn(() => Promise.resolve({ data: {} }))
}))
/**
 * 企业成员面板（MyEnterprise 页面内嵌）会在挂载时拉一次成员列表。
 * 不打桩它虽然不会让本文件失败（面板自己 catch 了错误），但在 jsdom 里会真的发起一次
 * 网络请求并打印 ECONNREFUSED 噪音 —— 本测试的契约是"页面发出去的 payload"，
 * 与成员列表无关，因此这里直接桩成空列表。
 */
vi.mock('@/api/enterpriseMember', () => ({
  getEnterpriseMembers: vi.fn(() => Promise.resolve({ data: [] })),
  addEnterpriseMember: vi.fn(() => Promise.resolve({})),
  disableEnterpriseMember: vi.fn(() => Promise.resolve({}))
}))

import {
  getEnterpriseInfo as getProducerInfo,
  updateEnterprise as updateProducer,
  getMyWaste,
  updateWaste,
  publishWaste
} from '@/api/producer'
import {
  getEnterpriseInfo as getDisposerInfo,
  updateEnterprise as updateDisposer,
  submitPlan,
  addProduct,
  updateProduct,
  getProducts
} from '@/api/disposer'
import { getWasteDetail } from '@/api/public'
import ProducerMyEnterprise from '@/views/producer/MyEnterprise.vue'
import DisposerMyEnterprise from '@/views/disposer/MyEnterprise.vue'
import PlanSubmit from '@/views/disposer/PlanSubmit.vue'
import MyWaste from '@/views/producer/MyWaste.vue'
import WastePublish from '@/views/producer/WastePublish.vue'
import MyProducts from '@/views/disposer/MyProducts.vue'

/**
 * 各 DTO 源文件相对本测试文件的路径
 * <p>
 * 从仓库里直接读 Java 源码，而不是在前端再抄一份字段清单 —— 抄一份就一定会漂移，
 * 而"两边字段名不一致"正是本文件要防的那类缺陷。
 */
const DTO_PATHS = {
  producerEnterprise:
    '../../../../solid-waste-enterprise/src/main/java/com/solidwaste/enterprise/dto/ProducerEnterpriseDTO.java',
  disposerEnterprise:
    '../../../../solid-waste-enterprise/src/main/java/com/solidwaste/enterprise/dto/DisposerEnterpriseDTO.java',
  disposalPlan:
    '../../../../solid-waste-disposal/src/main/java/com/solidwaste/disposal/dto/DisposalPlanDTO.java',
  wastePublish:
    '../../../../solid-waste-waste/src/main/java/com/solidwaste/waste/dto/WastePublishDTO.java',
  disposalProduct:
    '../../../../solid-waste-disposal/src/main/java/com/solidwaste/disposal/dto/DisposalProductDTO.java'
}

/**
 * 从 Java DTO 源码解析出字段清单
 *
 * 先把块注释/行注释剥掉，避免注释里出现的示例字段名干扰解析
 * （例如 disposalTypes 的注释里就提到过 wasteTypes 这个名字）。
 *
 * @param {string} relativePath DTO 源文件相对路径
 * @returns {{all: string[], required: string[]}} all=全部字段名；required=带 @NotBlank/@NotNull 的字段名
 */
function parseDtoFields(relativePath) {
  const path = fileURLToPath(new URL(relativePath, import.meta.url))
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

const producerDto = parseDtoFields(DTO_PATHS.producerEnterprise)
const disposerDto = parseDtoFields(DTO_PATHS.disposerEnterprise)
const planDto = parseDtoFields(DTO_PATHS.disposalPlan)
const wastePublishDto = parseDtoFields(DTO_PATHS.wastePublish)
const productDto = parseDtoFields(DTO_PATHS.disposalProduct)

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
      expect(planDto.all.length).toBeGreaterThan(3)
      expect(wastePublishDto.all.length).toBeGreaterThan(5)
      expect(productDto.all.length).toBeGreaterThan(2)
      expect(producerDto.required).toEqual(
        expect.arrayContaining(['enterpriseName', 'contactPerson', 'contactPhone'])
      )
      expect(disposerDto.required).toEqual(
        expect.arrayContaining(['enterpriseName', 'contactPerson', 'contactPhone', 'disposalCapacity'])
      )
      expect(planDto.required).toEqual(
        expect.arrayContaining(['wasteId', 'disposalMethod', 'planContent', 'quotedPrice', 'agreedQuantity'])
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
      // 白名单已清空：`description`（企业简介）由 V3 迁移补上了库列与 DTO 字段
      const pendingDecision = []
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
      // 白名单已清空：`description` 已由 V3 补列；`disposalMethod` 输入框已移除
      // （后端只有 disposal_types 一列，设计上同时充当"处置方式"与"可处置固废类型"）
      const pendingDecision = []
      const unknown = Object.keys(payload).filter(
        (k) => !disposerDto.all.includes(k) && !pendingDecision.includes(k)
      )
      expect(unknown, `这些字段后端不认识、会被静默丢弃：${unknown.join(', ')}`).toEqual([])
    })
  })

  describe('提交处置方案 PlanSubmit.vue', () => {
    /** 模拟 GET /api/public/waste/:id 的真实返回（字段名取自 WasteDetailVO） */
    const waste = {
      id: 22,
      wasteName: '钢渣',
      categoryName: '工业固废',
      quantity: 1,
      hazardLevel: 1,
      enterpriseName: '北京化工有限公司',
      enterpriseCity: '北京市'
    }

    /**
     * 挂载「提交处置方案」页并填满必填项
     * <p>
     * 该页依赖 route.params.wasteId，所以要给一个最小路由。
     * 填值方式说明：
     *   - 处置方式是 el-select，用 setValue 会向组件派发 update:modelValue
     *   - 方案内容是唯一的第一个 textarea
     *   - 三个 el-input-number 按 DOM 顺序为：可处置量 / 报价 / 预计周期
     */
    async function mountAndFillPlan() {
      getWasteDetail.mockResolvedValue({ data: waste })

      const router = createRouter({
        history: createMemoryHistory(),
        routes: [{ path: '/disposer/plan/:wasteId', name: 'PlanSubmit', component: PlanSubmit }]
      })
      router.push('/disposer/plan/22')
      await router.isReady()

      const wrapper = mount(PlanSubmit, {
        global: { plugins: [router, ElementPlus, createPinia()] }
      })
      await flushPromises()

      await wrapper.findAllComponents({ name: 'ElSelect' })[0].setValue('填埋')
      await wrapper.findAll('textarea')[0].setValue('采用磁选+破碎工艺，预计7天完成')
      const numbers = wrapper.findAll('.el-input-number input')
      await numbers[1].setValue('1005')   // 报价(元/吨)
      await numbers[2].setValue('7')      // 预计周期(天)
      await numbers[3].setValue('25.5')   // 运输里程(公里) —— 处置企业申报值（V4 新增）
      await flushPromises()

      const btn = wrapper.findAll('button').filter((b) => b.text().trim() === '提交方案')
      expect(btn.length, '应能找到「提交方案」按钮').toBeGreaterThan(0)
      await btn[0].trigger('click')
      await flushPromises()
      return wrapper
    }

    it('提交时所有必填字段都要按后端字段名发出去（原缺陷：只发了 capacity/price）', async () => {
      await mountAndFillPlan()

      const payload = capturedPayload(submitPlan)
      for (const field of planDto.required) {
        expect(payload[field], `必填字段 ${field} 必须出现在请求体中且非空`).toBeTruthy()
      }
      // 直接盯住当初出错的那两项：键名必须是 agreedQuantity / quotedPrice
      expect(Number(payload.agreedQuantity)).toBe(1)
      expect(Number(payload.quotedPrice)).toBe(1005)
      expect(payload.wasteId).toBe(22)
      expect(payload.planContent).toBe('采用磁选+破碎工艺，预计7天完成')
      // 申报运输里程：V4 新增，由处置企业填。系统按坐标算的那条路同城必然得 0，
      // 所以这个值才是「运输路线」页主展示的里程 —— 它必须在请求体里发出去。
      expect(Number(payload.declaredDistance)).toBe(25.5)
    })

    it('表单声明的字段名都必须能在 DTO 里找到（estimatedDays/remark 为待决策项）', async () => {
      await mountAndFillPlan()

      const payload = capturedPayload(submitPlan)
      // 白名单已清空：`estimatedDays` 与 `planRemark` 都由 V3 迁移补上了库列与 DTO 字段
      // （planRemark 用的是独立的 plan_remark 列，不是会被评价覆盖的 remark）
      const pendingDecision = []
      const unknown = Object.keys(payload).filter(
        (k) => !planDto.all.includes(k) && !pendingDecision.includes(k)
      )
      expect(unknown, `这些字段后端不认识、会被静默丢弃：${unknown.join(', ')}`).toEqual([])
    })
  })

  describe('发布固废 WastePublish.vue', () => {
    /**
     * 挂载发布页并填满必填项后点「发 布」
     * 该页依赖 useRouter（发布成功后跳转），所以要给一个最小路由。
     */
    async function mountAndPublish() {
      const router = createRouter({
        history: createMemoryHistory(),
        routes: [{ path: '/producer/waste/publish', name: 'WastePublish', component: WastePublish }]
      })
      router.push('/producer/waste/publish')
      await router.isReady()

      const wrapper = mount(WastePublish, {
        global: { plugins: [router, ElementPlus, createPinia()] }
      })
      await flushPromises()

      await wrapper.find('input[placeholder="请输入固废名称"]').setValue('TMP 钢渣')
      await wrapper.findAllComponents({ name: 'ElSelect' })[0].setValue(1)   // 固废分类
      const numbers = wrapper.findAll('.el-input-number input')
      await numbers[0].setValue('12')                                        // 数量
      await wrapper.find('input[placeholder="请输入固废存放地址"]').setValue('北京市海淀区')
      await flushPromises()

      const btn = wrapper.findAll('button').filter((b) => b.text().replace(/\s/g, '') === '发布')
      expect(btn.length, '应能找到「发布」按钮').toBeGreaterThan(0)
      await btn[0].trigger('click')
      await flushPromises()
      return wrapper
    }

    it('发布时所有必填字段都要按后端字段名发出去', async () => {
      await mountAndPublish()

      const payload = capturedPayload(publishWaste)
      for (const field of wastePublishDto.required) {
        expect(payload[field], `必填字段 ${field} 必须出现在请求体中且非空`).toBeTruthy()
      }
      expect(payload.wasteName).toBe('TMP 钢渣')
      expect(payload.categoryId).toBe(1)
    })

    it('请求体里不得出现 DTO 不认识的字段（city 已移除）', async () => {
      await mountAndPublish()

      const payload = capturedPayload(publishWaste)
      // 白名单已清空：`description`（备注说明）由 V3 迁移补上了库列与 DTO 字段
      const pendingDecision = []
      const unknown = Object.keys(payload).filter(
        (k) => !wastePublishDto.all.includes(k) && !pendingDecision.includes(k)
      )
      expect(unknown, `这些字段后端不认识、会被静默丢弃：${unknown.join(', ')}`).toEqual([])
      // 曾经的 city 必填项已整项移除：后端没有该字段，选了也白选
      expect(payload.city).toBeUndefined()
    })
  })

  describe('我的固废→编辑 MyWaste.vue', () => {
    /** 列表接口返回的是固废实体（queryByProducer 的返回类型就是 WasteInfo） */
    const wasteRow = {
      id: 22,
      wasteName: '钢渣',
      categoryId: 1,
      quantity: 1,
      storageAddress: '北京市海淀区',
      status: 1,
      publishTime: '2026-09-23 23:54:25'
    }

    /** 挂载 → 点「编辑」打开弹窗 → 点「保存」 */
    async function mountAndSave() {
      getMyWaste.mockResolvedValue({ data: { records: [wasteRow], total: 1 } })
      const wrapper = mount(MyWaste, { global: { plugins: [ElementPlus, createPinia()] } })
      await flushPromises()

      const editBtn = wrapper.findAll('button').filter((b) => b.text().trim() === '编辑')
      expect(editBtn.length, '应能找到「编辑」按钮').toBeGreaterThan(0)
      await editBtn[0].trigger('click')
      await flushPromises()

      const saveBtn = wrapper.findAll('button').filter((b) => b.text().trim() === '保存')
      expect(saveBtn.length, '应能找到弹窗里的「保存」按钮').toBeGreaterThan(0)
      await saveBtn[0].trigger('click')
      await flushPromises()
      return wrapper
    }

    it('保存修改时必填字段齐全（原缺陷：完全没有 categoryId，必定 400）', async () => {
      await mountAndSave()

      const payload = capturedPayload(updateWaste)
      for (const field of wastePublishDto.required) {
        expect(payload[field], `必填字段 ${field} 必须出现在请求体中且非空`).toBeTruthy()
      }
      // 直接盯住当初缺失的那一项
      expect(payload.categoryId).toBe(1)
      expect(payload.wasteName).toBe('钢渣')
    })

    it('请求体里不得出现 DTO 不认识的字段（id 已改为走路径变量）', async () => {
      await mountAndSave()

      const payload = capturedPayload(updateWaste)
      // 白名单已清空：`description`（备注）由 V3 迁移补上了库列与 DTO 字段
      const pendingDecision = []
      const unknown = Object.keys(payload).filter(
        (k) => !wastePublishDto.all.includes(k) && !pendingDecision.includes(k)
      )
      expect(unknown, `这些字段后端不认识、会被静默丢弃：${unknown.join(', ')}`).toEqual([])
      // id 必须只在 URL 里，不能混进请求体
      expect(payload.id).toBeUndefined()
    })
  })

  describe('再生产品 MyProducts.vue', () => {
    /** 列表接口返回 DisposalProduct 实体 */
    const productRow = {
      id: 5,
      productName: '再生骨料',
      productDesc: '用于路基垫层',
      sourceWaste: '建筑垃圾',
      status: 1,
      createTime: '2026-09-01 10:00:00'
    }

    /** 打开「添加产品」弹窗，填必填项后保存 */
    async function mountAndAdd() {
      getProducts.mockResolvedValue({ data: [productRow] })
      const wrapper = mount(MyProducts, { global: { plugins: [ElementPlus, createPinia()] } })
      await flushPromises()

      const addBtn = wrapper.findAll('button').filter((b) => b.text().trim() === '添加产品')
      expect(addBtn.length, '应能找到「添加产品」按钮').toBeGreaterThan(0)
      await addBtn[0].trigger('click')
      await flushPromises()

      const nameInput = wrapper.find('input[placeholder="请输入产品名称"]')
      expect(nameInput.exists()).toBe(true)
      await nameInput.setValue('再生砖')

      const saveBtn = wrapper.findAll('button').filter((b) => b.text().trim() === '保存')
      await saveBtn[0].trigger('click')
      await flushPromises()
      return wrapper
    }

    it('新增产品必须发出 productName（原缺陷：发的是 name，必定 400）', async () => {
      await mountAndAdd()

      const payload = capturedPayload(addProduct)
      for (const field of productDto.required) {
        expect(payload[field], `必填字段 ${field} 必须出现在请求体中且非空`).toBeTruthy()
      }
      expect(payload.productName).toBe('再生砖')
    })

    it('请求体里不得出现 DTO 不认识的字段（id 不进请求体）', async () => {
      await mountAndAdd()

      const payload = capturedPayload(addProduct)
      const unknown = Object.keys(payload).filter((k) => !productDto.all.includes(k))
      expect(unknown, `这些字段后端不认识、会被静默丢弃：${unknown.join(', ')}`).toEqual([])
    })

    it('编辑时把该行数据按 DTO 字段名回填并发回（含 sourceWaste/productDesc）', async () => {
      getProducts.mockResolvedValue({ data: [productRow] })
      const wrapper = mount(MyProducts, { global: { plugins: [ElementPlus, createPinia()] } })
      await flushPromises()

      const editBtn = wrapper.findAll('button').filter((b) => b.text().trim() === '编辑')
      await editBtn[0].trigger('click')
      await flushPromises()

      // 回填：名称输入框应显示该行数据
      expect(wrapper.find('input[placeholder="请输入产品名称"]').element.value).toBe('再生骨料')

      const saveBtn = wrapper.findAll('button').filter((b) => b.text().trim() === '保存')
      await saveBtn[0].trigger('click')
      await flushPromises()

      const payload = capturedPayload(updateProduct)
      expect(payload.productName).toBe('再生骨料')
      expect(payload.sourceWaste).toBe('建筑垃圾')
      expect(payload.productDesc).toBe('用于路基垫层')
    })
  })
})

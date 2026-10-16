/**
 * 列表/详情页**读取**的字段 ↔ 后端**实际返回**的字段 —— 契约测试
 *
 * 背景（与 `formDtoContract.test.js` 是同一类缺陷的"另一半"）：
 * 那个文件管的是"前端发出去的 payload 字段名对不对"，本文件管"前端读回来的字段名对不对"。
 * 后者同样**不报任何错** —— 读一个后端不存在的键，只会在页面上渲染成空白，
 * 既没有异常也没有日志。已实际发生 5 次：
 *   - 再生产品列表读 `name/category/price/unit`，实体是 `productName/productDesc/sourceWaste` → 4 列全空
 *   - 处置方案列表与详情读 `capacity/price`，VO 提供的是 `agreedQuantity/quotedPrice` → 2 处全空
 *   - 分类管理读 `row.level`，而实体与库都没有该列 → 层级列恒显示"三级"
 *   - 我的固废读 `categoryName`，而后端返回的是实体、不含分类名
 *   - 订单管理/我的订单读 `quantity/price`，VO 提供的是 `agreedQuantity/quotedPrice` → 2 页 4 列全空
 *
 * **本文件查不出的第六次、也是目前唯一一次"名字合法但语义错位"**：处置方案详情的「备注」
 * 读的是 `remark`，而后端**确实有** `remark` 字段 —— 所以 ⊆ 检查必然通过；
 * 但那是「订单评价备注」（产生企业完成订单时写入并整列覆盖），方案备注是 `planRemark`。
 * 后果比空白更糟：订单被评价后，这里会把对方的评价内容当成「方案备注」显示出来。
 * 这类缺陷只能反过来从**写入侧**兜住，见文件末尾的 `writeFieldsAreVisible`。
 *
 * 做法：**从 Java 源码解析出真实字段名**（含父类），再扫描 .vue 里对这些对象的字段访问，
 * 断言"页面读的字段"⊆"后端有的字段"。页面用到的类由下面的 CASES 显式声明 ——
 * 这份声明就是契约本身，改接口/改页面时都必须回到这里。
 *
 * 注意：`allowExtra` 里的每一项都是**已知的、待决策的**缺口（见账本），
 * 不是"可以随便加"的白名单；新增项必须同时在账本里留下记录。
 */
import { describe, it, expect } from 'vitest'
import { readFileSync, readdirSync } from 'node:fs'
import { fileURLToPath } from 'node:url'
import { dirname, join, relative } from 'node:path'

/** 本测试文件所在目录 → 仓库根（上溯 4 层：__tests__ → views → src → solid-waste-web） */
const HERE = dirname(fileURLToPath(import.meta.url))
const REPO_ROOT = join(HERE, '..', '..', '..', '..')
const SRC = join(HERE, '..', '..')

/** 从 Java 源码解析出 private 字段名 */
function javaFields(repoRelativePath) {
  const code = readFileSync(join(REPO_ROOT, repoRelativePath), 'utf8')
    .replace(/\/\*[\s\S]*?\*\//g, '')
    .replace(/\/\/.*$/gm, '')
  return [...code.matchAll(/\bprivate\s+\S+\s+(\w+)\s*;/g)].map((m) => m[1])
}

function vueSource(srcRelativePath) {
  return readFileSync(join(SRC, srcRelativePath), 'utf8')
}

/**
 * 这些名字**不是**后端字段，需要在扫描结果里排除
 * `value` 是 Vue ref 的取值访问（`currentPlan.value`），不是数据键。
 */
const NOT_A_FIELD = ['value']

/**
 * 契约用例：页面 ↔ 它消费的数据来源（Java 类，需含父类以取全字段）
 *
 * @property {string}   vue        页面相对 src/ 的路径
 * @property {string[]} java       该页消费的所有 Java 类（VO/实体 + 其父类）
 * @property {string[]} prefixes   模板里指向"一行数据"的变量名（用于抓 xxx.field 访问）
 * @property {string[]} allowExtra 已知待决策的缺口，必须与账本一致
 */
const CASES = [
  {
    name: '处置方案列表 MyPlans.vue',
    vue: 'views/disposer/MyPlans.vue',
    // GET /api/disposer/order/list → PageResult<DisposalOrderVO>，而 DisposalOrderVO extends DisposalOrder
    java: [
      'solid-waste-disposal/src/main/java/com/solidwaste/disposal/dto/DisposalOrderVO.java',
      'solid-waste-disposal/src/main/java/com/solidwaste/disposal/entity/DisposalOrder.java',
      'solid-waste-common/src/main/java/com/solidwaste/common/BaseEntity.java'
    ],
    prefixes: ['currentPlan'],
    allowExtra: []
  },
  {
    name: '再生产品 MyProducts.vue',
    vue: 'views/disposer/MyProducts.vue',
    // GET /api/disposer/product/list → List<DisposalProduct>
    java: [
      'solid-waste-disposal/src/main/java/com/solidwaste/disposal/entity/DisposalProduct.java',
      'solid-waste-common/src/main/java/com/solidwaste/common/BaseEntity.java'
    ],
    prefixes: ['prodForm', 'row'],
    allowExtra: []
  },
  {
    name: '分类管理 CategoryManage.vue',
    vue: 'views/admin/CategoryManage.vue',
    java: [
      'solid-waste-waste/src/main/java/com/solidwaste/waste/entity/WasteCategory.java',
      'solid-waste-common/src/main/java/com/solidwaste/common/BaseEntity.java'
    ],
    prefixes: ['row'],
    // 层级已改为由 parent_id 推导（后端与库都没有 level 列），因此不再需要放行
    allowExtra: []
  },
  {
    name: '我的固废 MyWaste.vue',
    vue: 'views/producer/MyWaste.vue',
    // GET /api/producer/waste/list → PageResult<WasteDetailVO>（已补齐 categoryName）
    java: [
      'solid-waste-waste/src/main/java/com/solidwaste/waste/dto/WasteDetailVO.java',
      'solid-waste-waste/src/main/java/com/solidwaste/waste/entity/WasteInfo.java',
      'solid-waste-common/src/main/java/com/solidwaste/common/BaseEntity.java'
    ],
    prefixes: ['row', 'editForm'],
    // 白名单已清空：categoryName 由后端返回 WasteDetailVO 提供，
    // description 由 V3 迁移补进了 WasteInfo
    allowExtra: []
  },
  {
    name: '处置订单 MyOrders.vue（处置端）',
    vue: 'views/disposer/MyOrders.vue',
    // GET /api/disposer/order/list → PageResult<DisposalOrderVO>
    java: [
      'solid-waste-disposal/src/main/java/com/solidwaste/disposal/dto/DisposalOrderVO.java',
      'solid-waste-disposal/src/main/java/com/solidwaste/disposal/entity/DisposalOrder.java',
      'solid-waste-common/src/main/java/com/solidwaste/common/BaseEntity.java'
    ],
    prefixes: ['row', 'currentRow'],
    // 「当前进度」已改为由 status 推导（后端没有进度字段）
    allowExtra: []
  },
  {
    name: '订单管理 OrderManage.vue（产生端）',
    vue: 'views/producer/OrderManage.vue',
    // GET /api/producer/order/list → PageResult<DisposalOrderVO>
    java: [
      'solid-waste-disposal/src/main/java/com/solidwaste/disposal/dto/DisposalOrderVO.java',
      'solid-waste-disposal/src/main/java/com/solidwaste/disposal/entity/DisposalOrder.java',
      'solid-waste-common/src/main/java/com/solidwaste/common/BaseEntity.java'
    ],
    prefixes: ['row', 'currentOrder'],
    allowExtra: []
  },
  {
    name: '固废市场 WasteMarket.vue（处置端）',
    vue: 'views/disposer/WasteMarket.vue',
    // GET /api/disposer/waste/market → PageResult<WasteDetailVO>
    java: [
      'solid-waste-waste/src/main/java/com/solidwaste/waste/dto/WasteDetailVO.java',
      'solid-waste-waste/src/main/java/com/solidwaste/waste/entity/WasteInfo.java',
      'solid-waste-common/src/main/java/com/solidwaste/common/BaseEntity.java'
    ],
    prefixes: ['row'],
    allowExtra: []
  },
  {
    name: '固废列表 WasteList.vue（公开）',
    vue: 'views/WasteList.vue',
    // GET /api/public/waste/list → PageResult<WasteDetailVO>
    java: [
      'solid-waste-waste/src/main/java/com/solidwaste/waste/dto/WasteDetailVO.java',
      'solid-waste-waste/src/main/java/com/solidwaste/waste/entity/WasteInfo.java',
      'solid-waste-common/src/main/java/com/solidwaste/common/BaseEntity.java'
    ],
    prefixes: ['row'],
    allowExtra: []
  },
  {
    name: '企业详情 EnterpriseDetail.vue',
    vue: 'views/EnterpriseDetail.vue',
    // 该页有两块数据：
    //   ① 「该企业的固废」表格 → /public/waste/list → WasteDetailVO（下方 java 校验的就是它）
    //   ② 企业本体 → /public/enterprise/{type}/{id}，返回的是**手拼的 Map**，不是类型化 VO，
    //      因此 `enterprise.xxx` 那部分无法用 Java 字段比对 —— 这也是 prefixes 里不放
    //      'enterprise' 的原因（放进去会把 Map 的 key 全判成未知字段）。
    java: [
      'solid-waste-waste/src/main/java/com/solidwaste/waste/dto/WasteDetailVO.java',
      'solid-waste-waste/src/main/java/com/solidwaste/waste/entity/WasteInfo.java',
      'solid-waste-common/src/main/java/com/solidwaste/common/BaseEntity.java'
    ],
    prefixes: [],
    allowExtra: []
  },
  {
    name: '知识库管理 KnowledgeManage.vue',
    vue: 'views/admin/KnowledgeManage.vue',
    // 两张表：知识库列表 → List<KnowledgeBase>；文档列表 → List<KnowledgeDocument>
    java: [
      'solid-waste-ai/src/main/java/com/solidwaste/ai/entity/KnowledgeBase.java',
      'solid-waste-ai/src/main/java/com/solidwaste/ai/entity/KnowledgeDocument.java',
      'solid-waste-common/src/main/java/com/solidwaste/common/BaseEntity.java'
    ],
    // row：两张表格的行；currentDoc：「查看内容」对话框持有的那一行文档。
    // 对话框直接复用列表返回的 content 字段（不再发额外请求），因此它读的字段
    // 必须与 KnowledgeDocument 一致，否则正文会静默显示为空。
    prefixes: ['row', 'currentDoc'],
    allowExtra: []
  },
  {
    name: '数据大屏 DataDashboard.vue（管理端）',
    vue: 'views/admin/DataDashboard.vue',
    // 五个统计接口：overview / city / category / order-trend / region
    java: [
      'solid-waste-statistics/src/main/java/com/solidwaste/statistics/dto/OverviewVO.java',
      'solid-waste-statistics/src/main/java/com/solidwaste/statistics/dto/CityStatsVO.java',
      'solid-waste-statistics/src/main/java/com/solidwaste/statistics/dto/OrderTrendVO.java',
      'solid-waste-statistics/src/main/java/com/solidwaste/statistics/dto/RegionStatsVO.java'
    ],
    // overview 是概览接口解构出来的对象；row 是各列表 map 时的单行入参
    prefixes: ['overview', 'row'],
    // 唯一放行项：分类统计接口 `/public/statistics/category` 返回的是
    // `List<Map<String,Object>>`（key 为 categoryName / categoryCode / wasteCount / totalQuantity / children），
    // 没有对应的 Java 类型可比对 —— 与该接口自己的类注释警告一致（"模块里最容易踩的坑"）。
    // 若把该接口改成强类型 VO（CategoryStatsVO），这条 allowExtra 就应当删掉。
    // 账本第 35 条记录在案。
    allowExtra: ['categoryName']
  },
  {
    name: '门户首页 Portal.vue（公开）',
    vue: 'views/Portal.vue',
    // 三个接口：最新固废列表（WasteDetailVO）/ 平台概览（OverviewVO）/ 三地对比（RegionStatsVO）
    java: [
      'solid-waste-statistics/src/main/java/com/solidwaste/statistics/dto/OverviewVO.java',
      'solid-waste-statistics/src/main/java/com/solidwaste/statistics/dto/RegionStatsVO.java',
      'solid-waste-waste/src/main/java/com/solidwaste/waste/dto/WasteDetailVO.java',
      'solid-waste-waste/src/main/java/com/solidwaste/waste/entity/WasteInfo.java',
      'solid-waste-common/src/main/java/com/solidwaste/common/BaseEntity.java'
    ],
    prefixes: ['overview', 'row'],
    allowExtra: []
  },
  {
    name: 'AI 用量 AiUsage.vue（管理端只读）',
    vue: 'views/admin/AiUsage.vue',
    // GET /api/admin/ai-usage → Result<AiUsageReportVO>，明细 items 的元素是 AiUsageMonthlyVO。
    // 两个类都不继承 BaseEntity（报表不是持久化实体，没有 id/createTime/逻辑删除列）。
    java: [
      'solid-waste-ai/src/main/java/com/solidwaste/ai/quota/AiUsageReportVO.java',
      'solid-waste-ai/src/main/java/com/solidwaste/ai/quota/AiUsageMonthlyVO.java'
    ],
    // row 是明细表格的单行；汇总四个数字走的是 `report?.xxx`（可选链，
    // 不被本文件的 prefix. 正则捕获），因此由 AiUsageReportVO 自身被登记来兜住。
    prefixes: ['row'],
    allowExtra: []
  }
]

/**
 * 有数据表格、但**无法**做 Java 字段比对的页面（必须写明原因）
 * <p>
 * 这不是"跳过检查"的捷径：下面的完整性用例会要求每个含 `<el-table-column prop=...>`
 * 的页面要么在 CASES 里、要么在这里登记原因，新增页面时无法悄悄漏过。
 */
const EXEMPT = [
  {
    vue: 'views/admin/EnterpriseAudit.vue',
    // 企业审核列表由 EnterpriseAdminMapper 的 UNION ALL 查询返回
    // Map<String,Object>，列名是 SQL 里的字符串别名（type/name/creditCode/...），
    // 不存在对应的 Java 类型可比对。别名已在 Mapper 注释与控制器测试中人工核对过。
    reason: '数据源是 UNION 查询的 Map，非类型化 VO'
  }
]

/** 枚举 src/ 下所有 .vue（排除测试目录） */
function allVueFiles(dir = SRC, acc = []) {
  for (const entry of readdirSync(dir, { withFileTypes: true })) {
    const full = join(dir, entry.name)
    if (entry.isDirectory()) {
      if (entry.name === '__tests__' || entry.name === 'node_modules') continue
      allVueFiles(full, acc)
    } else if (entry.name.endsWith('.vue')) {
      acc.push(full)
    }
  }
  return acc
}

/**
 * 去掉注释再扫描
 * <p>
 * 必须去注释：代码里常常**在注释中解释**"这里不再读 row.xxx"或"刻意不写 prop=yyy"，
 * 若不去注释，这些说明文字会被当成真实的字段访问，产生假阳性。
 * 行注释只匹配"整行以 // 开头"的形式，避免误伤字符串里的 `//`。
 */
function stripComments(src) {
  return src
    .replace(/<!--[\s\S]*?-->/g, '')
    .replace(/\/\*[\s\S]*?\*\//g, '')
    .replace(/^\s*\/\/.*$/gm, '')
}

/** 取出某个用例里"页面读到的字段名" */
function readFields(vue, prefixes) {
  const src = stripComments(vueSource(vue))
  const names = new Set()

  // 1) el-table-column / el-form-item 上的 prop="xxx"
  for (const m of src.matchAll(/\bprop="(\w+)"/g)) names.add(m[1])

  // 2) 模板与脚本里对"一行数据"的字段访问：currentPlan.xxx / row.xxx / editForm.xxx ...
  for (const prefix of prefixes) {
    const re = new RegExp(`\\b${prefix}\\.(\\w+)`, 'g')
    for (const m of src.matchAll(re)) names.add(m[1])
  }

  return [...names].filter((n) => !NOT_A_FIELD.includes(n))
}

const DISPOSAL_SERVICE =
  'solid-waste-disposal/src/main/java/com/solidwaste/disposal/service/impl/DisposalServiceImpl.java'

/**
 * 从 `submitPlan` 方法体里解析出所有 `order.setXxx(...)` 的字段名
 *
 * 只截取该方法（而不是整个文件）：同一个文件里 `completeOrder` 也有 `order.setRemark(...)`，
 * 全文件扫描会把评价备注也算成方案写入字段。方法体从声明处截到下一个 4 空格缩进的 `}`。
 */
function submitPlanWrittenFields() {
  const code = readFileSync(join(REPO_ROOT, DISPOSAL_SERVICE), 'utf8')
    .replace(/\/\*[\s\S]*?\*\//g, '')
    .replace(/^\s*\/\/.*$/gm, '')

  const start = code.indexOf('public DisposalOrderVO submitPlan(')
  if (start < 0) return []

  const end = code.indexOf('\n    }', start)
  const body = code.slice(start, end < 0 ? undefined : end)

  return [...body.matchAll(/order\.set(\w+)\(/g)]
    .map((m) => m[1].charAt(0).toLowerCase() + m[1].slice(1))
}

/**
 * `submitPlan` 写入、但**确实不需要**在详情页展示的字段（每项须写明原因）
 * <p>
 * 这与 allowExtra 一样不是"随便加"的白名单：新增一项等于承认又有字段只写不读。
 */
const NOT_DISPLAYED = {
  orderNo: '订单编号：列表与详情页都没有展示（订单以固废名称标识）',
  wasteId: '内部外键：页面展示的是查出来的固废名称 wasteName',
  producerId: '内部外键：页面展示的是产生企业名称 producerName',
  disposerId: '内部外键：页面展示的是处置企业名称 disposerName'
}

/**
 * 方案详情页 —— 处置端（自己提交的方案）与产生端（对方提交的方案）
 * 两边应当看到同一套方案信息，因此对同一份写入字段做同样的断言。
 */
const PLAN_DETAIL_PAGES = [
  { vue: 'views/disposer/MyPlans.vue', prefixes: ['currentPlan'] },
  { vue: 'views/producer/OrderManage.vue', prefixes: ['row', 'currentOrder'] }
]

describe('列表/详情页字段 ↔ 后端返回字段 的契约', () => {
  it.each(CASES)('$name：读的字段后端都有', ({ vue, java, prefixes, allowExtra }) => {
    const allowed = new Set(java.flatMap(javaFields))
    const used = readFields(vue, prefixes)
    const unknown = used.filter((k) => !allowed.has(k) && !allowExtra.includes(k))

    expect(
      unknown,
      `${vue} 读了后端不返回的字段，页面上会静默渲染成空白：${unknown.join(', ')}`
    ).toEqual([])
  })

  it('契约用例自身的健全性：解析器确实解析到了字段', () => {
    // 防止"因为解析不到字段所以空跑通过"
    for (const c of CASES) {
      const allowed = c.java.flatMap(javaFields)
      expect(allowed.length, `${c.name} 的 Java 字段解析结果不应为空`).toBeGreaterThan(3)
      expect(readFields(c.vue, c.prefixes).length, `${c.name} 应能从页面里解析出字段访问`).toBeGreaterThan(0)
    }
  })

  it('allowExtra 里的每一项都必须在账本里有对应记录', () => {
    // allowExtra 不是"随便加"的白名单，每一项都是**已知的、待决策的**缺口，
    // 必须同时在账本里留痕。这条用例就是防止有人悄悄往里加字段而不记录。
    const backlog = readFileSync(join(REPO_ROOT, 'docs', 'production-readiness-backlog.md'), 'utf8')
    for (const c of CASES) {
      for (const key of c.allowExtra) {
        expect(backlog, `allowExtra 的「${key}」应在账本中有记录`).toContain(key)
      }
    }
  })

  it('每个含数据表格的页面都必须在 CASES 或 EXEMPT 里登记（防止漏检）', () => {
    // 本用例是这套契约的"元保险"：
    // 最初的 CASES 是我手工挑的 4 个页面，结果漏掉了订单管理/我的订单 ——
    // 那两页读 quantity/price（后端返回的是 agreedQuantity/quotedPrice），
    // 「处置量」「报价」两列一直是空的。
    // 所以这里反过来枚举：只要页面里有 <el-table-column prop="...">，就必须被登记。
    const declared = new Set([...CASES.map((c) => c.vue), ...EXEMPT.map((e) => e.vue)])
    const tablePages = allVueFiles()
      .filter((f) => /<el-table-column[^>]*\bprop=/.test(stripComments(readFileSync(f, 'utf8'))))
      .map((f) => relative(SRC, f).replace(/\\/g, '/'))
      .map((p) => p.replace(/^\.\//, ''))
      .map((p) => p.replace(/^views\//, 'views/'))
      .sort()

    const missing = tablePages.filter((p) => !declared.has(p))
    expect(
      missing,
      `这些页面有数据表格却没登记契约（请加入 CASES，或在 EXEMPT 里写明为什么无法比对）：${missing.join(', ')}`
    ).toEqual([])
  })

  it('每个画 ECharts 图表的页面都必须在 CASES 里登记（防"图表数据是写死的"这类漏检）', () => {
    // 这条规则来自一次真实漏检：管理端「数据大屏」的四个图表数据全是文件里的常量数组，
    // 而顶部的「订单完成率」读的是后端**不存在**的 completionRate 字段（静默变成 0.0%）。
    // 那页既没有 el-table-column 也没有 el-descriptions，正好落在上面那条元保险的盲区里。
    // 图表页有一个稳定可枚举的特征：它一定 import 了 echarts。
    const declared = new Set([...CASES.map((c) => c.vue), ...EXEMPT.map((e) => e.vue)])
    const chartPages = allVueFiles()
      .filter((f) => /from\s+['"]echarts['"]/.test(stripComments(readFileSync(f, 'utf8'))))
      .map((f) => relative(SRC, f).replace(/\\/g, '/'))
      .sort()

    // 自检：扫描器必须真的找到图表页（否则"没扫到所以通过"是假绿）
    expect(chartPages.length, '应能扫到至少一个使用 echarts 的页面').toBeGreaterThan(0)

    const missing = chartPages.filter((p) => !declared.has(p))
    expect(
      missing,
      `这些页面画了 ECharts 图表却没登记字段契约（图表数据必须来自真实接口，请加入 CASES）：${missing.join(', ')}`
    ).toEqual([])
  })
})

/**
 * 「处置方案」写入的字段 ↔ 两个方案详情页**展示**的字段 —— 从写入侧兜底的契约
 *
 * 为什么需要单独一条：上面 describe 的规则是「页面读的字段 ⊆ 后端有的字段」，
 * 它天然查不出"字段存在、但选错了"这类语义错位（MyPlans 的「备注」读 `remark` 就能通过）。
 * 也查不出"压根没读"（预计周期、再生产品描述此前两个详情页都没有）。
 *
 * 规则：`DisposalServiceImpl#submitPlan` 里 `order.setXxx(...)` 写进去的每个字段，
 * 都是处置企业填的、产生企业需要看到的，因此必须在方案详情页出现。
 * 确实不该展示的（内部外键等）在 NOT_DISPLAYED 里逐条写明原因。
 */
describe('writeFieldsAreVisible —— 处置方案写入的字段必须在详情页可见', () => {
  it('解析器健全性：确实从 submitPlan 里解析到了写字段', () => {
    const written = submitPlanWrittenFields()
    expect(written).toContain('planRemark')
    expect(written).toContain('estimatedDays')
    expect(written).toContain('agreedQuantity')
  })

  it.each(PLAN_DETAIL_PAGES)('$vue 展示了 submitPlan 写入的全部字段', ({ vue, prefixes }) => {
    const shown = new Set(readFields(vue, prefixes))
    const missing = submitPlanWrittenFields()
      .filter((f) => !(f in NOT_DISPLAYED))
      .filter((f) => !shown.has(f))

    expect(
      missing,
      `${vue} 没有展示这些由 submitPlan 写入的字段（处置企业填了，这里看不到）：${missing.join(', ')}`
    ).toEqual([])
  })

  it('NOT_DISPLAYED 的每一项都写明了不展示的原因', () => {
    for (const [key, why] of Object.entries(NOT_DISPLAYED)) {
      expect(typeof why, `${key} 的原因必须是字符串`).toBe('string')
      expect(why.length, `${key} 必须写明不展示的原因`).toBeGreaterThan(4)
    }
  })
})

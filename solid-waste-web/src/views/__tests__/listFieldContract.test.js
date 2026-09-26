/**
 * 列表/详情页**读取**的字段 ↔ 后端**实际返回**的字段 —— 契约测试
 *
 * 背景（与 `formDtoContract.test.js` 是同一类缺陷的"另一半"）：
 * 那个文件管的是"前端发出去的 payload 字段名对不对"，本文件管"前端读回来的字段名对不对"。
 * 后者同样**不报任何错** —— 读一个后端不存在的键，只会在页面上渲染成空白，
 * 既没有异常也没有日志。已实际发生 4 次：
 *   - 再生产品列表读 `name/category/price/unit`，实体是 `productName/productDesc/sourceWaste` → 4 列全空
 *   - 处置方案列表与详情读 `capacity/price`，VO 提供的是 `agreedQuantity/quotedPrice` → 2 处全空
 *   - 分类管理读 `row.level`，而实体与库都没有该列 → 层级列恒显示"三级"
 *   - 我的固废读 `categoryName`，而后端返回的是实体、不含分类名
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
})

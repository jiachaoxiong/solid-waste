<template>
  <!--
    企业成员与记忆转交面板 —— 产生企业 / 处置企业两个「企业信息」页共用
    放在 components/ 而不是某个角色的 views/ 下：两侧接口与语义完全一致，
    复制两份必然漂移（改了一边忘了另一边）。
  -->
  <el-card v-loading="loading" class="member-panel" data-test="member-panel">
    <template #header>
      <div class="panel-header">
        <div>
          <span class="panel-title">企业成员</span>
          <span class="panel-desc">同一企业的员工各自拥有独立的 AI 记忆</span>
        </div>
        <el-button link type="primary" @click="loadMembers">刷新</el-button>
      </div>
    </template>

    <!--
      只有企业管理员能看成员/转交记忆（后端会拒绝员工账号）。
      对员工不是"报错"，而是"这里和你无关"：不弹红色 toast，只说明原因。
    -->
    <el-alert
      v-if="forbidden"
      type="info"
      :closable="false"
      show-icon
      title="仅企业管理员可以查看成员与转交记忆"
      data-test="forbidden-hint"
    />

    <template v-if="!forbidden">
    <!-- 成员列表：owner 行是企业归属账号（合成行），必须展示但不可停用 -->
    <el-table :data="members" size="small" empty-text="暂无成员" data-test="member-table">
      <el-table-column label="用户名" min-width="180">
        <template #default="{ row }">
          <span>{{ row.username }}</span>
          <el-tag v-if="row.owner" type="warning" size="small" effect="plain" style="margin-left:6px">
            归属账号
          </el-tag>
        </template>
      </el-table-column>
      <el-table-column label="角色" width="110">
        <template #default="{ row }">{{ roleLabel(row.memberRole) }}</template>
      </el-table-column>
      <el-table-column label="状态" width="110">
        <template #default="{ row }">
          <el-tag :type="row.status === 1 ? 'success' : 'info'" size="small">
            {{ row.status === 1 ? '正常' : '已停用' }}
          </el-tag>
        </template>
      </el-table-column>
      <el-table-column label="操作" width="100">
        <template #default="{ row }">
          <!--
            归属账号：不可停用（停用后企业将没有任何管理员，成员与记忆都无人可管）。
            用 tooltip 说明原因而不是直接隐藏按钮 —— 隐藏会让管理员以为"这个功能不存在"。
            注意 el-tooltip 需要真实 DOM 子节点才能接住 hover，disabled 的 el-button
            自身不派发鼠标事件，所以外面必须包一层 span。
          -->
          <el-tooltip v-if="row.owner" content="企业归属账号不可移除" placement="top">
            <span>
              <el-button link type="danger" disabled data-test="disable-btn">停用</el-button>
            </span>
          </el-tooltip>
          <el-button
            v-else
            link
            type="danger"
            data-test="disable-btn"
            :disabled="row.status !== 1"
            @click="handleDisable(row)"
          >
            停用
          </el-button>
        </template>
      </el-table-column>
    </el-table>

    <el-divider content-position="left">添加成员</el-divider>
    <el-form :inline="true" @submit.prevent>
      <el-form-item label="用户名">
        <!--
          只输用户名、不选 userId：管理员知道的是"张三的账号"，不是数据库主键。
          回车即提交（@keyup.enter）—— 添加成员是最常见的重复操作。
        -->
        <el-input
          v-model="addForm.username"
          placeholder="请输入已注册的用户名"
          clearable
          style="width:220px"
          data-test="username-input"
          @keyup.enter="handleAdd"
        />
      </el-form-item>
      <el-form-item label="角色">
        <el-select v-model="addForm.memberRole" placeholder="选择角色" style="width:140px">
          <el-option label="员工" value="STAFF" />
          <el-option label="管理员" value="ADMIN" />
        </el-select>
      </el-form-item>
      <el-form-item>
        <el-button type="primary" :loading="adding" data-test="add-btn" @click="handleAdd">
          添加
        </el-button>
      </el-form-item>
    </el-form>

    <el-divider content-position="left">AI 记忆转交</el-divider>
    <p class="handover-tip">
      员工离职或换岗时，把他名下的历史 AI 记忆交给接手人。转交后原账号不再拥有这段记忆，且不可撤销。
    </p>
    <el-form :inline="true" @submit.prevent>
      <el-form-item label="交出方">
        <el-select
          v-model="handoverForm.fromUserId"
          placeholder="选择交出方"
          style="width:180px"
          data-test="from-select"
        >
          <el-option
            v-for="m in candidates"
            :key="`from-${m.userId}`"
            :label="optionLabel(m)"
            :value="m.userId"
            :disabled="m.userId === handoverForm.toUserId"
          />
        </el-select>
      </el-form-item>
      <el-form-item label="接收方">
        <el-select
          v-model="handoverForm.toUserId"
          placeholder="选择接收方"
          style="width:180px"
          data-test="to-select"
        >
          <el-option
            v-for="m in candidates"
            :key="`to-${m.userId}`"
            :label="optionLabel(m)"
            :value="m.userId"
            :disabled="m.userId === handoverForm.fromUserId"
          />
        </el-select>
      </el-form-item>
      <el-form-item>
        <el-button type="warning" :loading="handovering" data-test="handover-btn" @click="handleHandover">
          转交记忆
        </el-button>
      </el-form-item>
    </el-form>
    </template>
  </el-card>
</template>

<script setup>
/**
 * 企业成员与 AI 记忆转交面板
 *
 * 背景（B 端口径）：一家企业会有多个员工账号。因此
 *   ① 记忆按**人**私有（不是按企业共享）—— 对话里会出现报价、产能、客户名；
 *   ② 人员变动时由企业管理员**手动转交**记忆，而不是自动继承；
 *   ③ 两个选项都只能从**当前企业的启用成员**里选，服务端还会再校验一次同企业。
 *
 * 交互约定（与全项目一致）：
 *   - 业务失败走后端 HTTP 200 + `Result.code`，`utils/request.js` 拦截器已经
 *     reject(new Error(res.message))，所以中文业务提示在 `e.message` 里；
 *   - 只有**含中文**的提示才直接展示给用户，英文技术文案（"Request failed with status code 500"、
 *     "Network Error"）一律换成中文兜底 —— 见 friendlyMessage()。
 */
import { ref, reactive, computed, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  getEnterpriseMembers,
  addEnterpriseMember,
  disableEnterpriseMember
} from '@/api/enterpriseMember'
import { handoverMemory } from '@/api/ai'

/** 成员列表（含后端合成的 owner 行） */
const members = ref([])

/** 列表加载状态 */
const loading = ref(false)

/**
 * 当前账号不是企业管理员（后端返回业务码 403）
 *
 * 员工账号登进「企业信息」页时也会挂载本面板，后端会拒绝。这不是异常，而是权限设计：
 * 弹一个红色报错会让员工以为系统坏了，所以这里换成一条说明并把整块功能收起来。
 */
const forbidden = ref(false)

/** 添加/转交按钮的独立加载态：两个操作互不阻塞，否则转交时输入框会被连坐禁用 */
const adding = ref(false)
const handovering = ref(false)

/** 添加成员表单 */
const addForm = reactive({
  username: '',
  /** 默认普通员工：把别人设成管理员应当是显式动作，不该是默认值 */
  memberRole: 'STAFF'
})

/** 记忆转交表单 */
const handoverForm = reactive({
  fromUserId: null,
  toUserId: null
})

/**
 * 可参与转交的成员
 *
 * 只放**启用**成员：把记忆转交给已停用账号等于把数据扔进黑洞（该账号无法登录、
 * 也就永远看不到这段记忆，且不能再次转出）。owner 行可以当接收方。
 */
const candidates = computed(() => members.value.filter((m) => m.status === 1))

/** 角色中文名 —— 后端只返回 ADMIN/STAFF，未知值原样显示（而不是显示 undefined） */
function roleLabel(role) {
  if (role === 'ADMIN') return '管理员'
  if (role === 'STAFF') return '员工'
  return role || '未知'
}

/** 下拉项文案：区分归属账号，避免同名时选错人 */
function optionLabel(member) {
  return member.owner ? `${member.username}（归属账号）` : member.username
}

/**
 * 把任意异常翻译成用户能看懂的一句话
 *
 * 判据是"含不含中文"而不是错误码白名单：后端对用户可见的提示都是中文，
 * 而 axios 的技术文案都是英文。把英文糊到用户脸上不如给一句人话兜底。
 *
 * @param {any} e 捕获到的异常
 * @param {string} fallback 需要展示兜底文案时的中文提示
 * @returns {string} 可直接展示的提示语
 */
function friendlyMessage(e, fallback) {
  const raw = e?.response?.data?.message || e?.message
  const isUserFacing = typeof raw === 'string' && /[\u4e00-\u9fa5]/.test(raw)
  return isUserFacing ? raw : fallback
}

/** 加载成员列表；失败时清空列表（宁可显示空，也不要展示上一家企业的成员） */
async function loadMembers() {
  loading.value = true
  try {
    const res = await getEnterpriseMembers()
    members.value = Array.isArray(res.data) ? res.data : []
    forbidden.value = false
  } catch (e) {
    members.value = []
    // 403 = "你不是企业管理员"：这是权限结论，不是故障，不能当报错弹
    if (e?.response?.data?.code === 403) {
      forbidden.value = true
    } else {
      ElMessage.error(friendlyMessage(e, '成员列表加载失败，请稍后重试'))
    }
  } finally {
    loading.value = false
  }
}

/** 添加成员 */
async function handleAdd() {
  const username = (addForm.username || '').trim()
  if (!username) {
    // 本地先拦一次：空用户名注定被后端拒绝（@NotBlank），没必要浪费一次往返
    ElMessage.warning('请输入用户名')
    return
  }
  adding.value = true
  try {
    await addEnterpriseMember({ username, memberRole: addForm.memberRole })
    ElMessage.success('成员添加成功')
    addForm.username = ''
    addForm.memberRole = 'STAFF'
    await loadMembers()
  } catch (e) {
    ElMessage.error(friendlyMessage(e, '添加成员失败，请稍后重试'))
  } finally {
    adding.value = false
  }
}

/** 停用成员（二次确认：当前没有"启用"接口，点错了只能找管理员回滚） */
async function handleDisable(row) {
  try {
    await ElMessageBox.confirm(
      `停用后 ${row.username} 将无法再以本企业员工身份使用系统，其 AI 记忆仍保留。确认停用？`,
      '确认停用成员',
      { type: 'warning', confirmButtonText: '确认停用', cancelButtonText: '取消' }
    )
  } catch {
    // 用户点了取消：静默返回，不提示（取消不是错误）
    return
  }
  try {
    await disableEnterpriseMember(row.userId)
    ElMessage.success('成员已停用')
    await loadMembers()
  } catch (e) {
    ElMessage.error(friendlyMessage(e, '停用成员失败，请稍后重试'))
  }
}

/** 转交记忆 */
async function handleHandover() {
  const { fromUserId, toUserId } = handoverForm
  if (!fromUserId || !toUserId) {
    ElMessage.warning('请选择交出方与接收方')
    return
  }
  if (fromUserId === toUserId) {
    // 下拉项已经互斥，这里只是兜底（也防止用键盘/脚本构造出同人转交）
    ElMessage.warning('交出方与接收方不能是同一个人')
    return
  }
  try {
    await ElMessageBox.confirm(
      '转交后原账号不再拥有这段记忆，操作不可撤销。确认转交？',
      '确认转交记忆',
      { type: 'warning', confirmButtonText: '确认转交', cancelButtonText: '取消' }
    )
  } catch {
    return
  }
  handovering.value = true
  try {
    const res = await handoverMemory({ fromUserId, toUserId })
    const moved = res.data?.movedMessages ?? 0
    // movedMessages = 0 是**成功**：交出方本来就没有记忆（新员工/从未提问）。
    // 这里必须单独给一句解释，否则用户会以为转交失败。
    if (moved === 0) {
      ElMessage.success('该账号没有历史记忆，已记录本次转交')
    } else {
      ElMessage.success(`已转交 ${moved} 条记忆`)
    }
    handoverForm.fromUserId = null
    handoverForm.toUserId = null
    await loadMembers()
  } catch (e) {
    ElMessage.error(friendlyMessage(e, '记忆转交失败，请稍后重试'))
  } finally {
    handovering.value = false
  }
}

onMounted(loadMembers)
</script>

<style scoped>
.member-panel {
  margin-top: 20px;
}
.panel-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
}
.panel-title {
  font-weight: 600;
}
.panel-desc {
  margin-left: 10px;
  font-size: 12px;
  color: #909399;
}
.handover-tip {
  margin: 0 0 12px;
  font-size: 12px;
  color: #909399;
}
</style>

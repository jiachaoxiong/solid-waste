<template>
  <div class="my-orders page-container">
    <PageHeader title="处置订单" description="管理处置订单和运输状态" />

    <el-card style="margin-top:16px">
      <el-radio-group v-model="statusFilter" @change="loadData" style="margin-bottom:16px">
        <el-radio-button value="">全部</el-radio-button>
        <el-radio-button :value="1">待确认</el-radio-button>
        <el-radio-button :value="2">已确认</el-radio-button>
        <el-radio-button :value="3">运输中</el-radio-button>
        <el-radio-button :value="4">处置中</el-radio-button>
        <el-radio-button :value="5">已完成</el-radio-button>
        <el-radio-button :value="6">已取消</el-radio-button>
      </el-radio-group>

      <SkeletonTable v-if="loading" :rows="5" />
      <template v-else>
      <el-table :data="tableData" stripe>
        <el-table-column prop="wasteName" label="固废名称" min-width="140" />
        <el-table-column prop="producerName" label="产生企业" min-width="160" />
        <el-table-column prop="agreedQuantity" label="处置量(吨)" width="110" align="center" />
        <el-table-column prop="disposalMethod" label="处置方式" width="100" align="center" />
        <!--
          「进度」在后端没有独立字段：updateProgress 改的就是订单 status，
          订单状态本身即阶段。原先这里读 row.currentProgress / row.progressPercent，
          两个键后端都不返回，于是进度条恒为 0%、文字恒为 '--'。
          现改为由 status 推导（映射关系见 statusPercent），文字沿用已有的 statusText。
        -->
        <el-table-column label="当前进度" width="180" align="center">
          <template #default="{ row }">
            <div class="progress-cell">
              <el-progress :percentage="statusPercent(row.status)" :status="statusPercent(row.status) === 100 ? 'success' : ''" />
              <span class="progress-text">{{ statusText(row.status) }}</span>
            </div>
          </template>
        </el-table-column>
        <el-table-column prop="status" label="状态" width="100" align="center">
          <template #default="{ row }">
            <el-tag :type="statusTag(row.status)">{{ statusText(row.status) }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="createTime" label="创建时间" width="180" align="center" />
        <el-table-column label="操作" width="220" fixed="right" align="center">
          <template #default="{ row }">
            <!--
              可推进的状态：已确认(2)→运输中(3)、运输中(3)→处置中(4)、处置中(4)→已完成(5)。
              「已完成/已取消」是终态，不再提供入口。
            -->
            <el-button v-if="row.status === 2 || row.status === 3 || row.status === 4" type="primary" link @click="openProgress(row)">
              更新进度
            </el-button>
            <el-button type="success" link @click="$router.push(`/disposer/route/${row.id}`)">运输路线</el-button>
            <el-button v-if="row.status === 1" type="danger" link @click="handleCancel(row)">取消</el-button>
          </template>
        </el-table-column>
      </el-table>

      <EmptyState v-if="tableData.length === 0" description="暂无处置订单" />

      <div class="pagination-wrap" v-if="total > 0">
        <el-pagination
          v-model:current-page="page"
          v-model:page-size="size"
          :total="total"
          layout="total, prev, pager, next"
          @change="loadData"
        />
      </div>
      </template>
    </el-card>

    <!-- 更新进度弹窗 -->
    <el-dialog v-model="progressVisible" title="更新处置进度" width="480px">
      <el-form label-width="100px">
        <el-form-item label="当前进度">
          <el-input v-model="progressText" placeholder="如：已完成运输，正在进行分拣处理" />
        </el-form-item>
        <el-form-item label="完成百分比">
          <el-slider v-model="progressPercent" :min="0" :max="100" show-input />
        </el-form-item>
        <el-form-item label="状态">
          <!--
            只提供「下一状态」一个选项：后端已加状态机校验（跳级/回退一律 409），
            让用户自由选状态只会制造必然失败的请求。
            当前状态 → 下一状态：已确认(2)→运输中(3)，运输中(3)→处置中(4)，处置中(4)→已完成(5)。
          -->
          <el-select v-model="progressStatus" style="width:100%" disabled>
            <el-option :label="nextStatusText" :value="progressStatus" />
          </el-select>
          <div class="status-hint">订单状态只能逐级推进，不可跳级或回退</div>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="progressVisible = false">取消</el-button>
        <el-button type="primary" @click="doUpdateProgress" :loading="updating">确认更新</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
/**
 * 处置企业订单管理 —— 管理处置订单和运输状态
 *
 * 功能：
 * - 按状态筛选订单
 * - 更新处置进度（状态、进度文字、完成百分比）
 * - 查看运输路线
 * - 取消订单（待确认状态才可取消）
 * - 分页
 */
import { ref, computed, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { getOrderList, updateProgress, cancelOrder } from '../../api/disposer'
import { useAuthStore } from '@/stores/useAuthStore'
import PageHeader from '@/components/PageHeader.vue'
import SkeletonTable from '@/components/SkeletonTable.vue'
import EmptyState from '@/components/EmptyState.vue'

const authStore = useAuthStore()

/** 列表加载状态 */
const loading = ref(false)

/** 更新进度按钮加载状态 */
const updating = ref(false)

/** 订单列表数据 */
const tableData = ref([])

/** 分页参数 */
const page = ref(1)
const size = ref(10)
const total = ref(0)

/** 订单状态筛选 */
const statusFilter = ref('')

/** 更新进度弹窗 */
const progressVisible = ref(false)
const progressText = ref('')       // 进度文字
const progressPercent = ref(0)     // 完成百分比 0-100
const progressStatus = ref(3)      // 订单状态（打开弹窗时会被设为「下一状态」）

/** 下一状态的中文文案 —— 状态选择器只展示这一个选项 */
const nextStatusText = computed(() => {
  const map = { 1: '待确认', 2: '已确认', 3: '运输中', 4: '处置中', 5: '已完成', 6: '已取消' }
  return map[progressStatus.value] ?? '不可推进'
})
const currentRow = ref(null)       // 当前操作的订单

onMounted(() => { loadData() })

async function loadData() {
  loading.value = true
  try {
    const res = await getOrderList(authStore.userInfo?.userId, statusFilter.value || undefined, page.value, size.value)
    tableData.value = res.data?.records || []
    total.value = res.data?.total || 0
  } catch (e) { /* ignore */ }
  finally { loading.value = false }
}

function openProgress(row) {
  currentRow.value = row
  progressText.value = ''
  progressPercent.value = statusPercent(row.status)
  // 预设为「下一状态」：后端状态机只允许逐级前进，让用户选当前状态或跳级都会被 409 拒绝
  progressStatus.value = nextStatusOf(row.status)
  progressVisible.value = true
}

/**
 * 当前状态 → 允许迁移的下一状态
 * <p>
 * 与后端 {@code OrderStatusEnum.ALLOWED_TRANSITIONS} 必须保持一致：
 * PENDING(1)→CONFIRMED(2)、CONFIRMED(2)→SHIPPING(3)、SHIPPING(3)→DISPOSING(4)、
 * DISPOSING(4)→COMPLETED(5)，终态（已完成/已取消）无可迁移目标。
 * <p>
 * 「已确认 → 运输中」由处置方在此触发；「待确认 → 已确认」由产废方在 OrderManage.vue 触发，
 * 因此本页面按钮只对 2/3/4 开放。
 *
 * @param {number} status 当前状态码
 * @returns {number|null} 下一状态码；无可迁移目标时返回 null
 */
function nextStatusOf(status) {
  const map = { 1: 2, 2: 3, 3: 4, 4: 5 }
  return map[status] ?? null
}

async function doUpdateProgress() {
  // 无可迁移目标（终态）时不该发请求 —— 按钮本身也不会出现，这里是防御
  if (progressStatus.value == null) {
    ElMessage.warning('当前订单状态不可再推进')
    return
  }
  updating.value = true
  try {
    await updateProgress(currentRow.value.id, progressStatus.value, authStore.userInfo?.userId)
    ElMessage.success('进度已更新')
    progressVisible.value = false
    loadData()
  } catch (e) { /* ignore */ }
  finally { updating.value = false }
}

async function handleCancel(row) {
  try {
    await ElMessageBox.confirm('确认取消该订单？此操作不可撤销', '警告', { type: 'warning' })
    await cancelOrder(row.id, authStore.userInfo?.userId)
    ElMessage.success('订单已取消')
    loadData()
  } catch (e) { /* cancelled */ }
}

/**
 * 状态 → el-tag 的 type
 * 只能是 primary / success / info / warning / danger：返回空串会触发 Element Plus
 * 的 prop 校验警告（「运输中 / 处置中」原本返回 ''，现改为 'primary'）。
 */
function statusTag(status) {
  const map = { 1: 'warning', 2: 'info', 3: 'primary', 4: 'primary', 5: 'success', 6: 'info' }
  return map[status] || 'info'
}

function statusText(status) {
  const map = { 1: '待确认', 2: '已确认', 3: '运输中', 4: '处置中', 5: '已完成', 6: '已取消' }
  return map[status] || status
}

/**
 * 订单状态 → 进度百分比
 * <p>
 * <b>这是"阶段换算"，不是真实进度。</b>后端没有独立的进度字段
 * （{@code updateProgress} 改的就是订单 status），所以进度条只能由状态推导。
 * 取值只是为了让进度条有视觉层次，<b>不要</b>拿它做任何判断或展示成精确进度；
 * 「已取消」按 0% 展示。
 * <p>
 * 若将来需要真实进度（如已运输里程、已处置吨数），必须新增字段而不是改这里的映射。
 */
function statusPercent(status) {
  const map = { 1: 10, 2: 30, 3: 60, 4: 80, 5: 100, 6: 0 }
  return map[status] ?? 0
}
</script>

<style scoped>
.my-orders h3 { font-size: 20px; color: #303133; }
.subtitle { color: #909399; margin-top: 4px; }
.progress-cell { display: flex; flex-direction: column; gap: 4px; }
.progress-text { font-size: 12px; color: #909399; }
.pagination-wrap { margin-top: 16px; display: flex; justify-content: flex-end; }
</style>

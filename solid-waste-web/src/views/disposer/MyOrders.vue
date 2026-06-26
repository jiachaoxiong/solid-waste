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
        <el-table-column prop="quantity" label="处置量(吨)" width="100" align="center" />
        <el-table-column prop="disposalMethod" label="处置方式" width="100" align="center" />
        <el-table-column prop="currentProgress" label="当前进度" width="180" align="center">
          <template #default="{ row }">
            <div class="progress-cell">
              <el-progress :percentage="row.progressPercent || 0" :status="row.progressPercent === 100 ? 'success' : ''" />
              <span class="progress-text">{{ row.currentProgress || '--' }}</span>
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
            <el-button v-if="row.status === 3 || row.status === 4" type="primary" link @click="openProgress(row)">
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
          <el-select v-model="progressStatus" style="width:100%">
            <el-option label="运输中" :value="3" />
            <el-option label="处置中" :value="4" />
            <el-option label="已完成" :value="5" />
          </el-select>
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
import { ref, computed, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { getOrderList, updateProgress, cancelOrder } from '../../api/disposer'
import { getUserInfo } from '../../utils/auth'
import PageHeader from '@/components/PageHeader.vue'
import SkeletonTable from '@/components/SkeletonTable.vue'
import EmptyState from '@/components/EmptyState.vue'

const userInfo = computed(() => getUserInfo())
const loading = ref(false)
const updating = ref(false)
const tableData = ref([])
const page = ref(1)
const size = ref(10)
const total = ref(0)
const statusFilter = ref('')

const progressVisible = ref(false)
const progressText = ref('')
const progressPercent = ref(0)
const progressStatus = ref(3)
const currentRow = ref(null)

onMounted(() => { loadData() })

async function loadData() {
  loading.value = true
  try {
    const res = await getOrderList(userInfo.value?.userId, statusFilter.value || undefined, page.value, size.value)
    tableData.value = res.data?.records || []
    total.value = res.data?.total || 0
  } catch (e) { /* ignore */ }
  finally { loading.value = false }
}

function openProgress(row) {
  currentRow.value = row
  progressText.value = row.currentProgress || ''
  progressPercent.value = row.progressPercent || 0
  progressStatus.value = row.status || 3
  progressVisible.value = true
}

async function doUpdateProgress() {
  updating.value = true
  try {
    await updateProgress(currentRow.value.id, progressStatus.value, userInfo.value?.userId)
    ElMessage.success('进度已更新')
    progressVisible.value = false
    loadData()
  } catch (e) { /* ignore */ }
  finally { updating.value = false }
}

async function handleCancel(row) {
  try {
    await ElMessageBox.confirm('确认取消该订单？此操作不可撤销', '警告', { type: 'warning' })
    await cancelOrder(row.id, userInfo.value?.userId)
    ElMessage.success('订单已取消')
    loadData()
  } catch (e) { /* cancelled */ }
}

function statusTag(status) {
  const map = { 1: 'warning', 2: 'info', 3: '', 4: '', 5: 'success', 6: 'info' }
  return map[status] || 'info'
}

function statusText(status) {
  const map = { 1: '待确认', 2: '已确认', 3: '运输中', 4: '处置中', 5: '已完成', 6: '已取消' }
  return map[status] || status
}
</script>

<style scoped>
.my-orders h3 { font-size: 20px; color: #303133; }
.subtitle { color: #909399; margin-top: 4px; }
.progress-cell { display: flex; flex-direction: column; gap: 4px; }
.progress-text { font-size: 12px; color: #909399; }
.pagination-wrap { margin-top: 16px; display: flex; justify-content: flex-end; }
</style>

<template>
  <div class="my-plans page-container">
    <PageHeader title="处置方案" description="管理和查看处置方案" />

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
        <el-table-column prop="disposalMethod" label="处置方式" width="100" align="center" />
        <el-table-column prop="capacity" label="处置量(吨)" width="100" align="center" />
        <el-table-column prop="price" label="报价(元/吨)" width="110" align="center" />
        <el-table-column prop="status" label="状态" width="100" align="center">
          <template #default="{ row }">
            <el-tag :type="statusTag(row.status)">{{ statusText(row.status) }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="createTime" label="提交时间" width="180" align="center" />
        <el-table-column label="操作" width="160" fixed="right" align="center">
          <template #default="{ row }">
            <el-button type="info" link @click="showDetail(row)">详情</el-button>
            <el-button v-if="row.status === 3 || row.status === 4" type="primary" link @click="$router.push(`/disposer/route/${row.id}`)">
              运输路线
            </el-button>
          </template>
        </el-table-column>
      </el-table>

      <EmptyState v-if="tableData.length === 0" description="暂无处置方案" />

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

    <!-- 详情弹窗 -->
    <el-dialog v-model="detailVisible" title="方案详情" width="600px">
      <el-descriptions v-if="currentPlan" :column="2" border>
        <el-descriptions-item label="固废名称">{{ currentPlan.wasteName }}</el-descriptions-item>
        <el-descriptions-item label="产生企业">{{ currentPlan.producerName }}</el-descriptions-item>
        <el-descriptions-item label="处置方式">{{ currentPlan.disposalMethod }}</el-descriptions-item>
        <el-descriptions-item label="处置量(吨)">{{ currentPlan.capacity }}</el-descriptions-item>
        <el-descriptions-item label="报价(元/吨)">{{ currentPlan.price }}</el-descriptions-item>
        <el-descriptions-item label="状态">{{ statusText(currentPlan.status) }}</el-descriptions-item>
        <el-descriptions-item label="方案内容" :span="2">{{ currentPlan.planContent }}</el-descriptions-item>
        <el-descriptions-item label="备注" :span="2">{{ currentPlan.remark || '--' }}</el-descriptions-item>
      </el-descriptions>
    </el-dialog>
  </div>
</template>

<script setup>
/**
 * 处置方案页面 —— 管理和查看已提交的处置方案
 *
 * 功能：
 * - 按状态筛选方案
 * - 查看方案详情弹窗
 * - 跳转到运输路线页面（已确认/运输中/处置中状态）
 * - 分页
 */
import { ref, onMounted } from 'vue'
import { getOrderList } from '../../api/disposer'
import { useAuthStore } from '@/stores/useAuthStore'
import PageHeader from '@/components/PageHeader.vue'
import SkeletonTable from '@/components/SkeletonTable.vue'
import EmptyState from '@/components/EmptyState.vue'

const authStore = useAuthStore()

/** 列表加载状态 */
const loading = ref(false)

/** 方案列表数据 */
const tableData = ref([])

/** 分页参数 */
const page = ref(1)
const size = ref(10)
const total = ref(0)

/** 状态筛选 */
const statusFilter = ref('')

/** 方案详情弹窗 */
const detailVisible = ref(false)
const currentPlan = ref(null)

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

function showDetail(row) {
  currentPlan.value = row
  detailVisible.value = true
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
.my-plans h3 { font-size: 20px; color: #303133; }
.subtitle { color: #909399; margin-top: 4px; }
.pagination-wrap { margin-top: 16px; display: flex; justify-content: flex-end; }
</style>

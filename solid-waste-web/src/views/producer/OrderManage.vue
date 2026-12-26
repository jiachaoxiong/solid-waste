<template>
  <div class="order-manage page-container">
    <PageHeader title="订单管理" description="查看和管理固废处置订单" />

    <!-- 状态筛选 -->
    <el-card style="margin-top:20px">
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
        <el-table-column prop="disposerName" label="处置企业" min-width="160" />
        <!-- 字段名取自后端 DisposalOrderVO（extends DisposalOrder）：处置量=agreedQuantity、报价=quotedPrice。
             这里曾经写 quantity / price —— 两个键后端都不返回，所以这两列**永远是空的**。 -->
        <el-table-column prop="agreedQuantity" label="处置量(吨)" width="110" align="center" />
        <el-table-column prop="quotedPrice" label="报价(元)" width="110" align="center" />
        <el-table-column prop="status" label="状态" width="100" align="center">
          <template #default="{ row }">
            <el-tag :type="statusTag(row.status)">{{ statusText(row.status) }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="createTime" label="创建时间" width="180" align="center" />
        <el-table-column label="操作" width="200" fixed="right" align="center">
          <template #default="{ row }">
            <el-button v-if="row.status === 1" type="success" link @click="handleConfirm(row)">
              确认方案
            </el-button>
            <!--
              后端状态机要求「处置中(4)」才能迁移到「已完成(5)」，
              因此这里只对 status === 4 开放 —— 运输中(3) 时点确认完成会被 409 拒绝。
            -->
            <el-button v-if="row.status === 4" type="primary" link @click="handleComplete(row)">
              确认完成
            </el-button>
            <el-button type="info" link @click="showDetail(row)">详情</el-button>
          </template>
        </el-table-column>
      </el-table>

      <EmptyState v-if="tableData.length === 0" description="暂无订单数据" />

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

    <!-- 评价弹窗 -->
    <el-dialog v-model="rateVisible" title="确认完成并评价" width="480px">
      <el-form label-width="80px">
        <el-form-item label="评分">
          <el-rate v-model="rating" />
        </el-form-item>
        <el-form-item label="评价">
          <el-input v-model="remark" type="textarea" :rows="3" placeholder="请填写评价内容" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="rateVisible = false">取消</el-button>
        <el-button type="primary" @click="doComplete" :loading="completing">确认完成</el-button>
      </template>
    </el-dialog>

    <!--
      ⚠️ 「备注」原来读的是 `remark` —— 那是**产生企业自己写的评价备注**
      （由本页的"确认完成并评价"写入），不是处置企业提交方案时填的备注。
      方案备注在独立的 `planRemark`（库列 plan_remark），两者必须分开展示。
      同时补上原本看不到的「预计周期」「再生产品描述」—— 这两项是处置企业
      在方案里填的，却一直没有渲染出来。
    -->
    <el-dialog v-model="detailVisible" title="订单详情" width="600px">
      <el-descriptions v-if="currentOrder" :column="2" border>
        <el-descriptions-item label="固废名称">{{ currentOrder.wasteName }}</el-descriptions-item>
        <el-descriptions-item label="处置企业">{{ currentOrder.disposerName }}</el-descriptions-item>
        <el-descriptions-item label="处置方式">{{ currentOrder.disposalMethod }}</el-descriptions-item>
        <el-descriptions-item label="处置量(吨)">{{ currentOrder.agreedQuantity }}</el-descriptions-item>
        <el-descriptions-item label="报价(元/吨)">{{ currentOrder.quotedPrice }}</el-descriptions-item>
        <el-descriptions-item label="预计周期(天)">{{ currentOrder.estimatedDays ?? '--' }}</el-descriptions-item>
        <!-- 处置企业申报的运输里程（不是系统按坐标估算的 estimatedDistance） -->
        <el-descriptions-item label="运输里程(公里)">{{ currentOrder.declaredDistance ?? '--' }}</el-descriptions-item>
        <el-descriptions-item label="状态">{{ statusText(currentOrder.status) }}</el-descriptions-item>
        <el-descriptions-item label="创建时间">{{ currentOrder.createTime }}</el-descriptions-item>
        <el-descriptions-item label="处置方案" :span="2">{{ currentOrder.planContent || '--' }}</el-descriptions-item>
        <el-descriptions-item label="再生产品描述" :span="2">{{ currentOrder.targetProduct || '--' }}</el-descriptions-item>
        <el-descriptions-item label="方案备注" :span="2">{{ currentOrder.planRemark || '--' }}</el-descriptions-item>
        <!-- 自己写的评价，没评价过就不占一行 -->
        <el-descriptions-item v-if="currentOrder.remark" label="我的评价" :span="2">{{ currentOrder.remark }}</el-descriptions-item>
      </el-descriptions>
    </el-dialog>
  </div>
</template>

<script setup>
/**
 * 产生企业订单管理 —— 查看和管理固废处置订单
 *
 * 功能：
 * - 按状态筛选：待确认、已确认、运输中、处置中、已完成、已取消
 * - 确认处置方案（状态 1→2）
 * - 确认完成并评价（状态 3/4→5）
 * - 订单详情弹窗
 * - 分页
 */
import { ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { confirmOrder, completeOrder } from '../../api/producer'
import { useAuthStore } from '@/stores/useAuthStore'
import request from '../../utils/request'
import PageHeader from '@/components/PageHeader.vue'
import SkeletonTable from '@/components/SkeletonTable.vue'
import EmptyState from '@/components/EmptyState.vue'

const authStore = useAuthStore()

/** 列表加载状态 */
const loading = ref(false)

/** 完成操作加载状态 */
const completing = ref(false)

/** 订单列表数据 */
const tableData = ref([])

/** 分页参数 */
const page = ref(1)
const size = ref(10)
const total = ref(0)

/** 订单状态筛选 */
const statusFilter = ref('')

/** 评价弹窗 */
const rateVisible = ref(false)
const rating = ref(0)       // 评分 1-5
const remark = ref('')      // 评价文字
const currentRow = ref(null) // 当前操作的订单

/** 订单详情弹窗 */
const detailVisible = ref(false)
const currentOrder = ref(null)

// 首次加载
import { onMounted } from 'vue'
onMounted(() => { loadData() })

async function loadData() {
  loading.value = true
  try {
    const res = await request.get('/producer/order/list', {
      params: {
        producerId: authStore.userInfo?.enterpriseId,
        status: statusFilter.value || undefined,
        page: page.value,
        size: size.value
      }
    })
    tableData.value = res.data?.records || []
    total.value = res.data?.total || 0
  } catch (e) { /* ignore */ }
  finally { loading.value = false }
}

async function handleConfirm(row) {
  try {
    await ElMessageBox.confirm('确认接受该处置方案？', '确认', { type: 'info' })
    await confirmOrder(row.id, authStore.userInfo?.enterpriseId)
    ElMessage.success('已确认方案')
    loadData()
  } catch (e) { /* cancelled */ }
}

function handleComplete(row) {
  currentRow.value = row
  // 默认 5 星：el-rate 初始为 0，而 0 不是合法评分（后端限定 1~5），直接提交会被 400 拒绝
  rating.value = 5
  remark.value = ''
  rateVisible.value = true
}

async function doComplete() {
  completing.value = true
  try {
    // rating 为 0 表示用户主动清空星级 —— 该参数是可选的，传 null 而非 0，避免触发后端范围校验
    await completeOrder(
      currentRow.value.id,
      authStore.userInfo?.enterpriseId,
      rating.value > 0 ? rating.value : null,
      remark.value
    )
    ElMessage.success('订单已完成')
    rateVisible.value = false
    loadData()
  } catch (e) { /* ignore */ }
  finally { completing.value = false }
}

function showDetail(row) {
  currentOrder.value = row
  detailVisible.value = true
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
</script>

<style scoped>
.order-manage h3 { font-size: 20px; color: #303133; margin-bottom: 4px; }
.pagination-wrap { margin-top: 16px; display: flex; justify-content: flex-end; }
</style>

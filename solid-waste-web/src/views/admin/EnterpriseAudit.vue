<template>
  <div class="enterprise-audit page-container">
    <PageHeader title="企业审核" description="审核企业注册申请" />

    <el-card style="margin-top:20px">
      <el-radio-group v-model="statusFilter" @change="loadData" style="margin-bottom:16px">
        <el-radio-button :value="0">待审核</el-radio-button>
        <el-radio-button :value="1">已通过</el-radio-button>
        <el-radio-button :value="2">已驳回</el-radio-button>
        <el-radio-button value="">全部</el-radio-button>
      </el-radio-group>

      <SkeletonTable v-if="loading" :rows="5" />
      <template v-else>
      <el-table :data="tableData" stripe>
        <el-table-column prop="name" label="企业名称" min-width="180" />
        <el-table-column prop="type" label="企业类型" width="100" align="center">
          <template #default="{ row }">
            <!-- type 必须是 primary/success/info/warning/danger 之一：传空串会触发 Element Plus 校验警告 -->
            <el-tag :type="row.type === 'PRODUCER' ? 'primary' : 'success'">
              {{ row.type === 'PRODUCER' ? '产生企业' : '处置企业' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="creditCode" label="信用代码" width="180" align="center" />
        <el-table-column prop="city" label="所在城市" width="100" align="center" />
        <el-table-column prop="contactPerson" label="联系人" width="100" align="center" />
        <el-table-column prop="contactPhone" label="联系电话" width="120" align="center" />
        <el-table-column prop="auditStatus" label="审核状态" width="100" align="center">
          <template #default="{ row }">
            <el-tag :type="auditTag(row.auditStatus)">{{ auditText(row.auditStatus) }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="registerTime" label="注册时间" width="180" align="center" />
        <el-table-column label="操作" width="180" fixed="right" align="center">
          <template #default="{ row }">
            <el-button type="info" link @click="showDetail(row)">查看</el-button>
            <template v-if="row.auditStatus === 0">
              <el-button type="success" link @click="handleApprove(row)">通过</el-button>
              <el-button type="danger" link @click="handleReject(row)">驳回</el-button>
            </template>
          </template>
        </el-table-column>
      </el-table>

      <EmptyState v-if="tableData.length === 0" description="暂无企业申请" />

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

    <!-- 企业详情弹窗 -->
    <el-dialog v-model="detailVisible" title="企业详情" width="700px">
      <el-descriptions v-if="currentEnterprise" :column="2" border>
        <el-descriptions-item label="企业名称">{{ currentEnterprise.name }}</el-descriptions-item>
        <el-descriptions-item label="企业类型">
          {{ currentEnterprise.type === 'PRODUCER' ? '产生企业' : '处置企业' }}
        </el-descriptions-item>
        <el-descriptions-item label="信用代码">{{ currentEnterprise.creditCode || '--' }}</el-descriptions-item>
        <el-descriptions-item label="行业类型">{{ currentEnterprise.industryType || '--' }}</el-descriptions-item>
        <el-descriptions-item label="所在城市">{{ currentEnterprise.city || '--' }}</el-descriptions-item>
        <el-descriptions-item label="详细地址">{{ currentEnterprise.address || '--' }}</el-descriptions-item>
        <el-descriptions-item label="联系人">{{ currentEnterprise.contactPerson || '--' }}</el-descriptions-item>
        <el-descriptions-item label="联系电话">{{ currentEnterprise.contactPhone || '--' }}</el-descriptions-item>
        <el-descriptions-item v-if="currentEnterprise.type === 'DISPOSER'" label="处置方式">{{ currentEnterprise.disposalMethod || '--' }}</el-descriptions-item>
        <el-descriptions-item v-if="currentEnterprise.type === 'DISPOSER'" label="年处置能力">{{ currentEnterprise.annualCapacity || '--' }} 吨</el-descriptions-item>
        <el-descriptions-item label="企业简介" :span="2">{{ currentEnterprise.description || '--' }}</el-descriptions-item>
      </el-descriptions>

      <template #footer>
        <el-button @click="detailVisible = false">关闭</el-button>
        <template v-if="currentEnterprise?.auditStatus === 0">
          <el-button type="success" @click="handleApprove(currentEnterprise); detailVisible = false">审核通过</el-button>
          <el-button type="danger" @click="handleReject(currentEnterprise); detailVisible = false">驳回</el-button>
        </template>
      </template>
    </el-dialog>

    <!-- 驳回原因弹窗 -->
    <el-dialog v-model="rejectVisible" title="驳回原因" width="450px">
      <el-input v-model="rejectReason" type="textarea" :rows="4" placeholder="请输入驳回原因" />
      <template #footer>
        <el-button @click="rejectVisible = false">取消</el-button>
        <el-button type="danger" @click="doReject" :loading="rejecting">确认驳回</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
/**
 * 企业审核页面 —— 管理员审核企业注册申请
 *
 * 功能：
 * - 按审核状态筛选：待审核(0)、已通过(1)、已驳回(2)、全部
 * - 查看企业详情弹窗
 * - 审核通过 / 驳回（需填写驳回原因）
 * - 分页列表
 */
import { ref, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { getEnterpriseAuditList, approveEnterprise, rejectEnterprise } from '@/api/admin'
import PageHeader from '@/components/PageHeader.vue'
import SkeletonTable from '@/components/SkeletonTable.vue'
import EmptyState from '@/components/EmptyState.vue'

/** 列表加载状态 */
const loading = ref(false)

/** 驳回操作加载状态 */
const rejecting = ref(false)

/** 企业审核列表数据 */
const tableData = ref([])

/** 分页参数：当前页码、每页条数、总条数 */
const page = ref(1)
const size = ref(10)
const total = ref(0)

/** 审核状态筛选：0 待审核 | 1 已通过 | 2 已驳回 */
const statusFilter = ref(0)

/** 企业详情弹窗 */
const detailVisible = ref(false)
const currentEnterprise = ref(null)

/** 驳回原因弹窗 */
const rejectVisible = ref(false)
const rejectReason = ref('')
const rejectTarget = ref(null)  // 待驳回的企业对象

onMounted(() => { loadData() })

async function loadData() {
  loading.value = true
  try {
    const res = await getEnterpriseAuditList({
      auditStatus: statusFilter.value !== '' ? statusFilter.value : undefined,
      page: page.value,
      size: size.value
    })
    tableData.value = res.data?.records || []
    total.value = res.data?.total || 0
  } catch (e) { /* ignore */ }
  finally { loading.value = false }
}

function showDetail(row) {
  currentEnterprise.value = row
  detailVisible.value = true
}

async function handleApprove(row) {
  try {
    await ElMessageBox.confirm('确认通过该企业审核？', '提示', { type: 'info' })
    // 必须把 row.type 一起传：两表主键各自自增，同 id 可能是另一类的企业
    await approveEnterprise(row.type, row.id)
    ElMessage.success('已通过审核')
    loadData()
  } catch (e) { /* cancelled */ }
}

function handleReject(row) {
  rejectTarget.value = row
  rejectReason.value = ''
  rejectVisible.value = true
}

async function doReject() {
  if (!rejectReason.value.trim()) {
    ElMessage.warning('请输入驳回原因')
    return
  }
  rejecting.value = true
  try {
    // 同样必须带 type —— 驳回也需要精确定位到「哪一张表的哪一个 id」
    await rejectEnterprise(rejectTarget.value.type, rejectTarget.value.id, rejectReason.value)
    ElMessage.success('已驳回')
    rejectVisible.value = false
    loadData()
  } catch (e) { /* ignore */ }
  finally { rejecting.value = false }
}

function auditTag(status) {
  const map = { 0: 'warning', 1: 'success', 2: 'danger' }
  return map[status] || 'info'
}

function auditText(status) {
  const map = { 0: '待审核', 1: '已通过', 2: '已驳回' }
  return map[status] || status
}
</script>

<style scoped>
.enterprise-audit h3 { font-size: 20px; color: #303133; }
.subtitle { color: #909399; margin-top: 4px; }
.pagination-wrap { margin-top: 16px; display: flex; justify-content: flex-end; }
</style>

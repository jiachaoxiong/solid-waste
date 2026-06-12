<template>
  <div class="dashboard">
    <h3>工作台</h3>
    <p class="subtitle">欢迎回来，{{ userInfo?.username || '用户' }}</p>

    <!-- 统计卡片 -->
    <el-row :gutter="20" style="margin-top:20px">
      <el-col :span="6" v-for="item in statCards" :key="item.label">
        <el-card class="stat-card" shadow="hover">
          <div class="stat-inner">
            <div class="stat-icon" :style="{ background: item.color }">{{ item.icon }}</div>
            <div class="stat-info">
              <div class="stat-value">{{ item.value }}</div>
              <div class="stat-label">{{ item.label }}</div>
            </div>
          </div>
        </el-card>
      </el-col>
    </el-row>

    <!-- 最近订单 -->
    <el-card style="margin-top:24px">
      <template #header><span>最近处置订单</span></template>
      <el-table :data="recentOrders" stripe v-loading="loading">
        <el-table-column prop="wasteName" label="固废名称" />
        <el-table-column prop="disposerName" label="处置企业" />
        <el-table-column prop="quantity" label="处置量(吨)" width="100" />
        <el-table-column prop="status" label="状态" width="120">
          <template #default="{ row }">
            <el-tag :type="statusTag(row.status)">{{ statusText(row.status) }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="createTime" label="创建时间" width="180" />
      </el-table>
    </el-card>
  </div>
</template>

<script setup>
import { ref, computed, onMounted } from 'vue'
import { getUserInfo } from '../../utils/auth'
import { getMyWaste, confirmOrder } from '../../api/producer'
import request from '../../utils/request'

const userInfo = computed(() => getUserInfo())
const loading = ref(false)
const recentOrders = ref([])

const statCards = ref([
  { label: '我的固废', value: 0, icon: '', color: '#409EFF' },
  { label: '进行中订单', value: 0, icon: '', color: '#E6A23C' },
  { label: '已完成订单', value: 0, icon: '', color: '#67C23A' },
  { label: '待确认方案', value: 0, icon: '', color: '#F56C6C' }
])

onMounted(async () => {
  loading.value = true
  try {
    const enterpriseId = userInfo.value?.enterpriseId
    if (enterpriseId) {
      // 获取我的固废统计
      const wasteRes = await getMyWaste(enterpriseId, 1, 1)
      statCards.value[0].value = wasteRes.data?.total || 0

      // 获取订单列表
      const orderRes = await request.get('/producer/order/list', { params: { producerId: enterpriseId, page: 1, size: 10 } })
      recentOrders.value = orderRes.data?.records || []
      const allOrders = orderRes.data?.records || []
      statCards.value[1].value = allOrders.filter(o => [3, 4].includes(o.status)).length  // 运输中+处置中
      statCards.value[2].value = allOrders.filter(o => o.status === 5).length  // 已完成
      statCards.value[3].value = allOrders.filter(o => o.status === 1).length  // 待确认
    }
  } catch (e) {
    // ignore
  } finally {
    loading.value = false
  }
})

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
.dashboard h3 { font-size: 20px; color: #303133; }
.subtitle { color: #909399; margin-top: 4px; }
.stat-card { cursor: pointer; }
.stat-inner { display: flex; align-items: center; gap: 16px; }
.stat-icon { width: 48px; height: 48px; border-radius: 10px; display: flex; align-items: center; justify-content: center; font-size: 24px; color: #fff; }
.stat-value { font-size: 24px; font-weight: bold; color: #303133; }
.stat-label { font-size: 13px; color: #909399; margin-top: 2px; }
</style>

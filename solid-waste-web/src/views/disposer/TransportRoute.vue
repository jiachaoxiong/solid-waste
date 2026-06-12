<template>
  <div class="transport-route">
    <el-breadcrumb separator="/" style="margin-bottom:16px">
      <el-breadcrumb-item :to="{ path: '/disposer/orders' }">处置订单</el-breadcrumb-item>
      <el-breadcrumb-item>运输路线</el-breadcrumb-item>
    </el-breadcrumb>

    <div v-loading="loading">
      <!-- 路线概览 -->
      <el-card v-if="routeData" style="margin-bottom:20px">
        <template #header><span>运输路线概览</span></template>
        <el-row :gutter="20">
          <el-col :span="6">
            <div class="metric-card">
              <div class="metric-label">总距离</div>
              <div class="metric-value">{{ routeData.distance }} <small>公里</small></div>
            </div>
          </el-col>
          <el-col :span="6">
            <div class="metric-card">
              <div class="metric-label">预计耗时</div>
              <div class="metric-value">{{ routeData.duration }} <small>小时</small></div>
            </div>
          </el-col>
          <el-col :span="6">
            <div class="metric-card">
              <div class="metric-label">预估成本</div>
              <div class="metric-value">{{ routeData.estimatedCost }} <small>元</small></div>
            </div>
          </el-col>
          <el-col :span="6">
            <div class="metric-card">
              <div class="metric-label">碳排放估算</div>
              <div class="metric-value">{{ routeData.carbonEmission || '--' }} <small>kg</small></div>
            </div>
          </el-col>
        </el-row>
      </el-card>

      <!-- 起点终点信息 -->
      <el-card v-if="routeData" style="margin-bottom:20px">
        <template #header><span>起终点信息</span></template>
        <el-descriptions :column="2" border>
          <el-descriptions-item label="起点">{{ routeData.startAddress || '--' }}</el-descriptions-item>
          <el-descriptions-item label="终点">{{ routeData.endAddress || '--' }}</el-descriptions-item>
          <el-descriptions-item label="起点经度">{{ routeData.startLng || '--' }}</el-descriptions-item>
          <el-descriptions-item label="起点纬度">{{ routeData.startLat || '--' }}</el-descriptions-item>
          <el-descriptions-item label="终点经度">{{ routeData.endLng || '--' }}</el-descriptions-item>
          <el-descriptions-item label="终点纬度">{{ routeData.endLat || '--' }}</el-descriptions-item>
          <el-descriptions-item label="固废名称">{{ orderInfo?.wasteName || '--' }}</el-descriptions-item>
          <el-descriptions-item label="产生企业">{{ orderInfo?.producerName || '--' }}</el-descriptions-item>
        </el-descriptions>
      </el-card>

      <!-- 路线节点 -->
      <el-card v-if="routeData && routeData.nodes && routeData.nodes.length > 0">
        <template #header><span>路线节点</span></template>
        <el-timeline>
          <el-timeline-item
            v-for="(node, index) in routeData.nodes"
            :key="index"
            :timestamp="node.address || '节点 ' + (index + 1)"
            :type="index === 0 ? 'primary' : index === routeData.nodes.length - 1 ? 'success' : ''"
          >
            {{ node.description || '' }}
            <template v-if="node.distanceFromStart">
              <span style="color:#909399;font-size:12px">距离起点 {{ node.distanceFromStart }} 公里</span>
            </template>
          </el-timeline-item>
        </el-timeline>
      </el-card>

      <el-empty v-if="!loading && !routeData" description="暂无路线数据" />
    </div>
  </div>
</template>

<script setup>
import { ref, onMounted } from 'vue'
import { useRoute } from 'vue-router'
import { calculateRouteByOrder, getOrderDetail } from '../../api/disposer'

const route = useRoute()
const loading = ref(false)
const routeData = ref(null)
const orderInfo = ref(null)

onMounted(async () => {
  loading.value = true
  try {
    const [routeRes, orderRes] = await Promise.all([
      calculateRouteByOrder(route.params.orderId),
      getOrderDetail(route.params.orderId)
    ])
    routeData.value = routeRes.data
    orderInfo.value = orderRes.data
  } catch (e) {
    // 如果路线API失败，构造默认展示数据
    routeData.value = {
      distance: '--',
      duration: '--',
      estimatedCost: '--',
      carbonEmission: '--',
      startAddress: '--',
      endAddress: '--',
      nodes: []
    }
  } finally {
    loading.value = false
  }
})
</script>

<style scoped>
.transport-route h3 { font-size: 20px; color: #303133; }
.metric-card { text-align: center; padding: 16px; background: #f5f7fa; border-radius: 8px; }
.metric-label { font-size: 13px; color: #909399; margin-bottom: 8px; }
.metric-value { font-size: 28px; font-weight: bold; color: #303133; }
.metric-value small { font-size: 14px; color: #909399; font-weight: normal; }
</style>

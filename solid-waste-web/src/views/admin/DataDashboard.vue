<template>
  <div class="data-dashboard">
    <h3>数据大屏</h3>
    <p class="subtitle">京津冀固废综合管理数据可视化</p>

    <!-- 顶部统计卡片 -->
    <el-row :gutter="16" style="margin-top:20px">
      <el-col :span="6" v-for="item in overviewCards" :key="item.label">
        <el-card class="overview-card" shadow="hover">
          <div class="card-inner">
            <div class="card-icon" :style="{ background: item.color }">{{ item.icon }}</div>
            <div class="card-info">
              <div class="card-value">{{ item.value }}</div>
              <div class="card-label">{{ item.label }}</div>
            </div>
          </div>
        </el-card>
      </el-col>
    </el-row>

    <!-- 图表区域 -->
    <el-row :gutter="16" style="margin-top:16px">
      <!-- 各城市固废分布柱状图 -->
      <el-col :span="12">
        <el-card>
          <template #header><span>各城市固废发布量</span></template>
          <div ref="cityChartRef" style="height:350px"></div>
        </el-card>
      </el-col>

      <!-- 固废分类占比饼图 -->
      <el-col :span="12">
        <el-card>
          <template #header><span>固废分类占比</span></template>
          <div ref="categoryPieRef" style="height:350px"></div>
        </el-card>
      </el-col>
    </el-row>

    <el-row :gutter="16" style="margin-top:16px">
      <!-- 月度趋势折线图 -->
      <el-col :span="12">
        <el-card>
          <template #header><span>订单月度趋势</span></template>
          <div ref="trendChartRef" style="height:350px"></div>
        </el-card>
      </el-col>

      <!-- 京津冀三地对比柱状图 -->
      <el-col :span="12">
        <el-card>
          <template #header><span>京津冀三地数据对比</span></template>
          <div ref="regionChartRef" style="height:350px"></div>
        </el-card>
      </el-col>
    </el-row>
  </div>
</template>

<script setup>
import { ref, onMounted, onUnmounted, nextTick } from 'vue'
import * as echarts from 'echarts'
import { getOverview, getRegionStats } from '../../api/public'
import request from '../../utils/request'

const cityChartRef = ref(null)
const categoryPieRef = ref(null)
const trendChartRef = ref(null)
const regionChartRef = ref(null)

let charts = []

const overviewCards = ref([
  { label: '产生企业总数', value: '--', icon: '', color: '#409EFF' },
  { label: '处置企业总数', value: '--', icon: '', color: '#67C23A' },
  { label: '固废发布总量', value: '--', icon: '', color: '#E6A23C' },
  { label: '订单完成率', value: '--', icon: '', color: '#F56C6C' }
])

// 模拟数据（后续可从API获取）
const cityData = [
  { name: '北京', value: 85 },
  { name: '天津', value: 62 },
  { name: '石家庄', value: 48 },
  { name: '唐山', value: 39 },
  { name: '保定', value: 35 },
  { name: '邯郸', value: 30 },
  { name: '廊坊', value: 25 },
  { name: '沧州', value: 22 },
  { name: '邢台', value: 20 },
  { name: '衡水', value: 18 },
  { name: '秦皇岛', value: 15 },
  { name: '张家口', value: 12 },
  { name: '承德', value: 10 }
]

const categoryData = [
  { name: '工业固废', value: 45 },
  { name: '建筑垃圾', value: 28 },
  { name: '生活垃圾', value: 18 },
  { name: '危险废物', value: 9 }
]

const trendMonths = ['1月','2月','3月','4月','5月','6月','7月','8月','9月','10月','11月','12月']
const orderTrend = [12, 15, 18, 22, 25, 30, 35, 32, 28, 26, 20, 16]
const completeTrend = [10, 13, 15, 19, 22, 26, 30, 28, 24, 22, 17, 14]

const regionCompare = [
  { region: '北京市', producer: 45, disposer: 30, waste: 85 },
  { region: '天津市', producer: 32, disposer: 22, waste: 62 },
  { region: '河北省', producer: 78, disposer: 48, waste: 142 }
]

onMounted(async () => {
  await loadOverview()
  await nextTick()
  initCharts()
  window.addEventListener('resize', handleResize)
})

onUnmounted(() => {
  window.removeEventListener('resize', handleResize)
  charts.forEach(c => c.dispose())
})

async function loadOverview() {
  try {
    const res = await getOverview()
    if (res.data) {
      overviewCards.value = [
        { label: '产生企业总数', value: res.data.totalProducers + '家', icon: '', color: '#409EFF' },
        { label: '处置企业总数', value: res.data.totalDisposers + '家', icon: '', color: '#67C23A' },
        { label: '固废发布总量', value: res.data.totalWastePublished + '条', icon: '', color: '#E6A23C' },
        { label: '订单完成率', value: (res.data.completionRate || 0).toFixed(1) + '%', icon: '', color: '#F56C6C' }
      ]
    }
  } catch (e) { /* use default */ }
}

function initCharts() {
  // 城市分布柱状图
  if (cityChartRef.value) {
    const chart = echarts.init(cityChartRef.value)
    chart.setOption({
      tooltip: { trigger: 'axis' },
      xAxis: {
        type: 'category',
        data: cityData.map(d => d.name),
        axisLabel: { rotate: 45, fontSize: 11 }
      },
      yAxis: { type: 'value', name: '数量(条)' },
      series: [{
        type: 'bar',
        data: cityData.map(d => d.value),
        itemStyle: {
          color: new echarts.graphic.LinearGradient(0, 0, 0, 1, [
            { offset: 0, color: '#409EFF' },
            { offset: 1, color: '#79bbff' }
          ])
        }
      }]
    })
    charts.push(chart)
  }

  // 分类占比饼图
  if (categoryPieRef.value) {
    const chart = echarts.init(categoryPieRef.value)
    chart.setOption({
      tooltip: { trigger: 'item' },
      legend: { bottom: 0 },
      series: [{
        type: 'pie',
        radius: ['45%', '70%'],
        center: ['50%', '45%'],
        data: categoryData,
        emphasis: { itemStyle: { shadowBlur: 10, shadowOffsetX: 0, shadowColor: 'rgba(0,0,0,0.5)' } },
        itemStyle: {
          color: (params) => ['#409EFF', '#67C23A', '#E6A23C', '#F56C6C'][params.dataIndex]
        }
      }]
    })
    charts.push(chart)
  }

  // 月度趋势折线图
  if (trendChartRef.value) {
    const chart = echarts.init(trendChartRef.value)
    chart.setOption({
      tooltip: { trigger: 'axis' },
      legend: { data: ['发布订单', '完成订单'] },
      xAxis: { type: 'category', data: trendMonths },
      yAxis: { type: 'value' },
      series: [
        { name: '发布订单', type: 'line', data: orderTrend, smooth: true, itemStyle: { color: '#409EFF' } },
        { name: '完成订单', type: 'line', data: completeTrend, smooth: true, itemStyle: { color: '#67C23A' } }
      ]
    })
    charts.push(chart)
  }

  // 京津冀三地对比
  if (regionChartRef.value) {
    const chart = echarts.init(regionChartRef.value)
    chart.setOption({
      tooltip: { trigger: 'axis' },
      legend: { data: ['产生企业', '处置企业', '固废发布'] },
      xAxis: { type: 'category', data: regionCompare.map(r => r.region) },
      yAxis: { type: 'value' },
      series: [
        { name: '产生企业', type: 'bar', data: regionCompare.map(r => r.producer), itemStyle: { color: '#409EFF' } },
        { name: '处置企业', type: 'bar', data: regionCompare.map(r => r.disposer), itemStyle: { color: '#67C23A' } },
        { name: '固废发布', type: 'bar', data: regionCompare.map(r => r.waste), itemStyle: { color: '#E6A23C' } }
      ]
    })
    charts.push(chart)
  }
}

function handleResize() {
  charts.forEach(c => c.resize())
}
</script>

<style scoped>
.data-dashboard h3 { font-size: 20px; color: #303133; }
.subtitle { color: #909399; margin-top: 4px; }
.overview-card { cursor: pointer; }
.card-inner { display: flex; align-items: center; gap: 16px; }
.card-icon { width: 48px; height: 48px; border-radius: 10px; display: flex; align-items: center; justify-content: center; font-size: 24px; color: #fff; }
.card-value { font-size: 24px; font-weight: bold; color: #303133; }
.card-label { font-size: 13px; color: #909399; margin-top: 2px; }
</style>

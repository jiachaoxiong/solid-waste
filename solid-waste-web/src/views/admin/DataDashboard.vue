<template>
  <div class="data-dashboard page-container">
    <PageHeader title="数据大屏" description="京津冀固废综合管理数据可视化" />

    <!-- 顶部统计卡片 -->
    <el-row :gutter="16" style="margin-top:20px">
      <el-col :span="6" v-for="(item, idx) in overviewCards" :key="idx">
        <SkeletonCard v-if="loading" />
        <StatCard v-else :label="item.label" :value="item.value" :icon="item.icon" :bg-color="item.bgColor" :icon-color="item.iconColor" />
      </el-col>
    </el-row>

    <!-- 图表区域 -->
    <el-row :gutter="16" style="margin-top:16px">
      <el-col :span="12">
        <el-card>
          <template #header><span>各城市固废发布量</span></template>
          <div ref="cityChartRef" style="height:350px"></div>
        </el-card>
      </el-col>
      <el-col :span="12">
        <el-card>
          <template #header><span>固废分类占比</span></template>
          <div ref="categoryPieRef" style="height:350px"></div>
        </el-card>
      </el-col>
    </el-row>

    <el-row :gutter="16" style="margin-top:16px">
      <el-col :span="12">
        <el-card>
          <template #header><span>订单月度趋势</span></template>
          <div ref="trendChartRef" style="height:350px"></div>
        </el-card>
      </el-col>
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
/**
 * 管理后台数据大屏 —— 京津冀固废综合数据可视化
 *
 * 包含四个图表：
 * 1. 各城市固废发布量（柱状图）
 * 2. 固废分类占比（饼图）
 * 3. 订单月度趋势（折线图）
 * 4. 京津冀三地数据对比（分组柱状图）
 *
 * 顶部四个统计卡片数据来自 getOverview() API
 */
import { ref, onMounted, onUnmounted, nextTick } from 'vue'
import * as echarts from 'echarts'
import { getOverview } from '@/api/public'
import PageHeader from '@/components/PageHeader.vue'
import StatCard from '@/components/StatCard.vue'
import SkeletonCard from '@/components/SkeletonCard.vue'

/** 各图表 DOM 引用 */
const cityChartRef = ref(null)
const categoryPieRef = ref(null)
const trendChartRef = ref(null)
const regionChartRef = ref(null)

/** 数据加载状态 */
const loading = ref(true)

/** ECharts 实例数组 —— 用于统一销毁和 resize */
let charts = []

/** 统计卡片数据 —— 初始为 '--'，加载后替换为真实数据 */
const overviewCards = ref([
  { label: '产生企业总数', value: '--', icon: 'OfficeBuilding', bgColor: '#e8f5e9', iconColor: '#2D8A56' },
  { label: '处置企业总数', value: '--', icon: 'Refresh', bgColor: '#e8f5e9', iconColor: '#2D8A56' },
  { label: '固废发布总量', value: '--', icon: 'Folder', bgColor: '#e8f5e9', iconColor: '#2D8A56' },
  { label: '订单完成率', value: '--', icon: 'TrendCharts', bgColor: '#e8f5e9', iconColor: '#2D8A56' }
])

const cityData = [
  { name: '北京', value: 85 }, { name: '天津', value: 62 }, { name: '石家庄', value: 48 },
  { name: '唐山', value: 39 }, { name: '保定', value: 35 }, { name: '邯郸', value: 30 },
  { name: '廊坊', value: 25 }, { name: '沧州', value: 22 }, { name: '邢台', value: 20 },
  { name: '衡水', value: 18 }, { name: '秦皇岛', value: 15 }, { name: '张家口', value: 12 }, { name: '承德', value: 10 }
]

const categoryData = [
  { name: '工业固废', value: 45 }, { name: '建筑垃圾', value: 28 },
  { name: '生活垃圾', value: 18 }, { name: '危险废物', value: 9 }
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
  try {
    const res = await getOverview()
    if (res.data) {
      overviewCards.value = [
        { label: '产生企业总数', value: res.data.totalProducers + '家', icon: 'OfficeBuilding', bgColor: '#e8f5e9', iconColor: '#2D8A56' },
        { label: '处置企业总数', value: res.data.totalDisposers + '家', icon: 'Refresh', bgColor: '#e8f5e9', iconColor: '#2D8A56' },
        { label: '固废发布总量', value: res.data.totalWastePublished + '条', icon: 'Folder', bgColor: '#e8f5e9', iconColor: '#2D8A56' },
        { label: '订单完成率', value: (res.data.completionRate || 0).toFixed(1) + '%', icon: 'TrendCharts', bgColor: '#e8f5e9', iconColor: '#2D8A56' }
      ]
    }
  } catch { /* use defaults */ }
  finally { loading.value = false }

  await nextTick()
  initCharts()
  window.addEventListener('resize', handleResize)
})

onUnmounted(() => {
  window.removeEventListener('resize', handleResize)
  charts.forEach(c => c.dispose())
})

function initCharts() {
  // 城市柱状图
  if (cityChartRef.value) {
    const chart = echarts.init(cityChartRef.value)
    chart.setOption({
      tooltip: { trigger: 'axis' },
      xAxis: { type: 'category', data: cityData.map(d => d.name), axisLabel: { rotate: 45, fontSize: 11 } },
      yAxis: { type: 'value', name: '数量(条)' },
      series: [{ type: 'bar', data: cityData.map(d => d.value),
        itemStyle: { color: new echarts.graphic.LinearGradient(0, 0, 0, 1, [{ offset: 0, color: '#2D8A56' }, { offset: 1, color: '#5BBD85' }]) } }]
    })
    charts.push(chart)
  }
  // 分类饼图
  if (categoryPieRef.value) {
    const chart = echarts.init(categoryPieRef.value)
    chart.setOption({
      tooltip: { trigger: 'item' }, legend: { bottom: 0 },
      series: [{ type: 'pie', radius: ['45%', '70%'], center: ['50%', '45%'], data: categoryData,
        emphasis: { itemStyle: { shadowBlur: 10, shadowOffsetX: 0, shadowColor: 'rgba(0,0,0,0.5)' } },
        itemStyle: { color: (p) => ['#2D8A56', '#67C23A', '#E6A23C', '#F56C6C'][p.dataIndex] } }]
    })
    charts.push(chart)
  }
  // 趋势折线
  if (trendChartRef.value) {
    const chart = echarts.init(trendChartRef.value)
    chart.setOption({
      tooltip: { trigger: 'axis' }, legend: { data: ['发布订单', '完成订单'] },
      xAxis: { type: 'category', data: trendMonths }, yAxis: { type: 'value' },
      series: [
        { name: '发布订单', type: 'line', data: orderTrend, smooth: true, itemStyle: { color: '#2D8A56' } },
        { name: '完成订单', type: 'line', data: completeTrend, smooth: true, itemStyle: { color: '#67C23A' } }
      ]
    })
    charts.push(chart)
  }
  // 京津冀对比
  if (regionChartRef.value) {
    const chart = echarts.init(regionChartRef.value)
    chart.setOption({
      tooltip: { trigger: 'axis' }, legend: { data: ['产生企业', '处置企业', '固废发布'] },
      xAxis: { type: 'category', data: regionCompare.map(r => r.region) }, yAxis: { type: 'value' },
      series: [
        { name: '产生企业', type: 'bar', data: regionCompare.map(r => r.producer), itemStyle: { color: '#2D8A56' } },
        { name: '处置企业', type: 'bar', data: regionCompare.map(r => r.disposer), itemStyle: { color: '#5BBD85' } },
        { name: '固废发布', type: 'bar', data: regionCompare.map(r => r.waste), itemStyle: { color: '#8DD4A8' } }
      ]
    })
    charts.push(chart)
  }
}

function handleResize() { charts.forEach(c => c.resize()) }
</script>

<style scoped>
.data-dashboard h3 { font-size: 20px; color: var(--text-primary); }
</style>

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
          <div v-if="cityStats.length" ref="cityChartRef" style="height:350px"></div>
          <EmptyState v-else description="暂无固废数据" />
        </el-card>
      </el-col>
      <el-col :span="12">
        <el-card>
          <template #header><span>固废分类占比</span></template>
          <div v-if="categoryStats.length" ref="categoryPieRef" style="height:350px"></div>
          <EmptyState v-else description="暂无分类数据" />
        </el-card>
      </el-col>
    </el-row>

    <el-row :gutter="16" style="margin-top:16px">
      <el-col :span="12">
        <el-card>
          <template #header><span>订单月度趋势（近 12 个月）</span></template>
          <div v-if="orderTrend.length" ref="trendChartRef" style="height:350px"></div>
          <EmptyState v-else description="暂无订单数据" />
        </el-card>
      </el-col>
      <el-col :span="12">
        <el-card>
          <template #header><span>京津冀三地数据对比</span></template>
          <div v-if="regionStats.length" ref="regionChartRef" style="height:350px"></div>
          <EmptyState v-else description="暂无地区数据" />
        </el-card>
      </el-col>
    </el-row>
  </div>
</template>

<script setup>
/**
 * 管理后台数据大屏 —— 京津冀固废综合数据可视化
 *
 * 四个图表与四张卡片**全部来自后端真实统计接口**（此前四个图表的数据是写死在
 * 本文件里的常量数组，卡片里的「订单完成率」还因为读了后端不存在的字段而恒显示 0.0%，
 * 见账本第 35 条）：
 *
 * | 展示项        | 接口                                        |
 * |--------------|---------------------------------------------|
 * | 四张指标卡     | GET /api/public/statistics/overview         |
 * | 各城市发布量   | GET /api/public/statistics/city             |
 * | 固废分类占比   | GET /api/public/statistics/category         |
 * | 订单月度趋势   | GET /api/public/statistics/order-trend      |
 * | 京津冀三地对比 | GET /api/public/statistics/region           |
 *
 * <b>四条约定（改本页时请遵守）</b>：
 * <ul>
 *   <li>五个请求用 {@code Promise.allSettled} <b>各自独立</b>处理：任何一个接口挂了，
 *       其它图表仍要正常渲染 —— 用 Promise.all 会让一次失败带走整页。</li>
 *   <li>接口返回为空时渲染 {@code EmptyState}（"暂无数据"），<b>绝不回落成写死的示例数字</b>。
 *       数据少不好看是数据的问题，不该用假数据掩盖。</li>
 *   <li>字段名必须与后端 VO 一致（{@code completionRate} / {@code cityName} /
 *       {@code wasteCount} / {@code month} / {@code createdOrders} 等），
 *       读错的字段不会报错、只会安静显示成 0 或空白；本页已纳入
 *       {@code listFieldContract} 的强制校验。</li>
 *   <li>图表用 {@code v-if="数据非空"} 挂载：ECharts 在宽高为 0 的容器上初始化会得到
 *       一个尺寸异常的画布，因此不能在空数据时仍然 init。</li>
 * </ul>
 */
import { ref, onMounted, onUnmounted, nextTick } from 'vue'
import * as echarts from 'echarts'
import { getOverview, getCityStats, getCategoryStats, getOrderTrend, getRegionStats } from '@/api/public'
import PageHeader from '@/components/PageHeader.vue'
import StatCard from '@/components/StatCard.vue'
import SkeletonCard from '@/components/SkeletonCard.vue'
import EmptyState from '@/components/EmptyState.vue'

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

/** 各城市固废发布量 → `[{ name, value }]` */
const cityStats = ref([])
/** 固废一级分类占比 → `[{ name, value }]` */
const categoryStats = ref([])
/** 订单月度趋势 → `[{ month, created, completed }]` */
const orderTrend = ref([])
/** 京津冀三地 → `[{ region, producer, disposer, waste }]` */
const regionStats = ref([])

onMounted(async () => {
  // 五个请求互不依赖：用 allSettled 保证"一个挂了不牵连其它"
  const [overviewRes, cityRes, categoryRes, trendRes, regionRes] = await Promise.allSettled([
    getOverview(),
    getCityStats(),
    getCategoryStats(),
    getOrderTrend(12),
    getRegionStats()
  ])

  if (overviewRes.status === 'fulfilled') {
    // 取到局部变量再逐字段读，便于字段契约测试扫描 overview.xxx
    const overview = overviewRes.value.data || {}
    overviewCards.value = [
      { label: '产生企业总数', value: overview.totalProducers + '家', icon: 'OfficeBuilding', bgColor: '#e8f5e9', iconColor: '#2D8A56' },
      { label: '处置企业总数', value: overview.totalDisposers + '家', icon: 'Refresh', bgColor: '#e8f5e9', iconColor: '#2D8A56' },
      { label: '固废发布总量', value: overview.totalWastePublished + '条', icon: 'Folder', bgColor: '#e8f5e9', iconColor: '#2D8A56' },
      // completionRate 由后端计算（已完成 ÷ 全部订单），此前后端没有这个字段 →
      // 前端读不到 → `|| 0` 兜成 0.0%，看起来像"完成率为零"而不是"取不到值"
      { label: '订单完成率', value: (overview.completionRate || 0).toFixed(1) + '%', icon: 'TrendCharts', bgColor: '#e8f5e9', iconColor: '#2D8A56' }
    ]
  }

  if (cityRes.status === 'fulfilled') {
    const rows = cityRes.value.data || []
    cityStats.value = rows.map((row) => ({ name: row.cityName, value: row.wasteCount }))
  }

  if (categoryRes.status === 'fulfilled') {
    const rows = categoryRes.value.data || []
    // 一级分类即使为 0 也会返回，饼图里要滤掉，否则会出现"0 条的扇区"
    categoryStats.value = rows
      .filter((row) => Number(row.wasteCount) > 0)
      .map((row) => ({ name: row.categoryName, value: row.wasteCount }))
  }

  if (trendRes.status === 'fulfilled') {
    const rows = trendRes.value.data || []
    orderTrend.value = rows.map((row) => ({
      month: row.month,
      created: row.createdOrders,
      completed: row.completedOrders
    }))
  }

  if (regionRes.status === 'fulfilled') {
    const rows = regionRes.value.data || []
    regionStats.value = rows.map((row) => ({
      region: row.regionName,
      producer: row.producerCount,
      disposer: row.disposerCount,
      waste: row.wasteCount
    }))
  }

  loading.value = false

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
      xAxis: { type: 'category', data: cityStats.value.map(d => d.name), axisLabel: { rotate: 45, fontSize: 11 } },
      yAxis: { type: 'value', name: '数量(条)' },
      series: [{ type: 'bar', data: cityStats.value.map(d => d.value),
        itemStyle: { color: new echarts.graphic.LinearGradient(0, 0, 0, 1, [{ offset: 0, color: '#2D8A56' }, { offset: 1, color: '#5BBD85' }]) } }]
    })
    charts.push(chart)
  }
  // 分类饼图
  if (categoryPieRef.value) {
    const chart = echarts.init(categoryPieRef.value)
    chart.setOption({
      tooltip: { trigger: 'item' }, legend: { bottom: 0 },
      series: [{ type: 'pie', radius: ['45%', '70%'], center: ['50%', '45%'], data: categoryStats.value,
        emphasis: { itemStyle: { shadowBlur: 10, shadowOffsetX: 0, shadowColor: 'rgba(0,0,0,0.5)' } },
        itemStyle: { color: (p) => ['#2D8A56', '#67C23A', '#E6A23C', '#F56C6C'][p.dataIndex] } }]
    })
    charts.push(chart)
  }
  // 趋势折线 —— 横轴用后端返回的连续月份（无数据月份已由后端补 0）
  if (trendChartRef.value) {
    const chart = echarts.init(trendChartRef.value)
    chart.setOption({
      tooltip: { trigger: 'axis' }, legend: { data: ['发布订单', '完成订单'] },
      xAxis: { type: 'category', data: orderTrend.value.map(d => d.month) },
      yAxis: { type: 'value', minInterval: 1 },
      series: [
        { name: '发布订单', type: 'line', data: orderTrend.value.map(d => d.created), smooth: true, itemStyle: { color: '#2D8A56' } },
        { name: '完成订单', type: 'line', data: orderTrend.value.map(d => d.completed), smooth: true, itemStyle: { color: '#67C23A' } }
      ]
    })
    charts.push(chart)
  }
  // 京津冀对比
  if (regionChartRef.value) {
    const chart = echarts.init(regionChartRef.value)
    chart.setOption({
      tooltip: { trigger: 'axis' }, legend: { data: ['产生企业', '处置企业', '固废发布'] },
      xAxis: { type: 'category', data: regionStats.value.map(r => r.region) }, yAxis: { type: 'value', minInterval: 1 },
      series: [
        { name: '产生企业', type: 'bar', data: regionStats.value.map(r => r.producer), itemStyle: { color: '#2D8A56' } },
        { name: '处置企业', type: 'bar', data: regionStats.value.map(r => r.disposer), itemStyle: { color: '#5BBD85' } },
        { name: '固废发布', type: 'bar', data: regionStats.value.map(r => r.waste), itemStyle: { color: '#8DD4A8' } }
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

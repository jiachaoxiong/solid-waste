<template>
  <div class="portal-home">
    <!-- Hero + 数据概览 非对称布局 -->
    <section class="hero-section">
      <div class="hero-left">
        <h1 class="hero-title">京津冀固废资源化利用平台</h1>
        <p class="hero-desc">连接固废产生企业与处置企业，推动固废资源化高效利用</p>
        <div class="hero-actions">
          <el-button type="primary" size="large" round @click="$router.push('/waste-list')">
            <el-icon><Search /></el-icon> 进入固废市场
          </el-button>
          <el-button size="large" round class="btn-outline" @click="$router.push('/register')">
            了解平台 <el-icon><ArrowRight /></el-icon>
          </el-button>
        </div>
      </div>
      <div class="hero-right">
        <div class="stats-grid">
          <div class="mini-stat" v-for="s in stats" :key="s.label">
            <div class="mini-stat-icon">{{ s.icon }}</div>
            <div class="mini-stat-info">
              <span class="mini-stat-value">{{ s.value }}</span>
              <span class="mini-stat-label">{{ s.label }}</span>
            </div>
          </div>
        </div>
        <div class="hero-search">
          <el-input
            v-model="keyword"
            placeholder="搜索固废名称、企业名称..."
            size="large"
            @keyup.enter="search"
            :prefix-icon="Search"
          />
        </div>
      </div>
    </section>

    <!-- 下方三列卡片 -->
    <section class="info-section">
      <div class="info-grid">
        <!-- 最新固废动态 -->
        <el-card class="info-card" shadow="hover">
          <template #header>
            <div class="card-header"><span>📋 最新固废动态</span><el-button type="primary" link size="small" @click="$router.push('/waste-list')">查看更多</el-button></div>
          </template>
          <div v-if="wasteList.length > 0" class="dynamic-list">
            <div v-for="item in wasteList.slice(0, 5)" :key="item.id" class="dynamic-item" @click="$router.push(`/waste/${item.id}`)">
              <span class="dynamic-name">{{ item.wasteName }}</span>
              <span class="dynamic-city">{{ item.enterpriseCity }}</span>
            </div>
          </div>
          <EmptyState v-else description="暂无固废信息" />
        </el-card>

        <!-- 数据概览简易图表 -->
        <el-card class="info-card" shadow="hover">
          <template #header><span>📊 京津冀数据概览</span></template>
          <!-- 数据为空时不 init 图表：ECharts 在空容器上初始化会得到尺寸异常的画布 -->
          <div v-if="regionStats.length" ref="regionChartRef" style="height:200px;"></div>
          <EmptyState v-else description="暂无地区数据" />
        </el-card>

        <!-- 分类导航 -->
        <el-card class="info-card" shadow="hover">
          <template #header><span>🏷️ 固废分类导航</span></template>
          <div class="category-tags">
            <div v-for="c in categories" :key="c.id" class="category-tag" @click="searchByCategory(c.id)">
              <span class="tag-emoji">{{ c.icon }}</span>
              <span class="tag-name">{{ c.name }}</span>
            </div>
          </div>
        </el-card>
      </div>
    </section>
  </div>
</template>

<script setup>
/**
 * 门户首页 —— 平台公开首页
 *
 * 页面结构：
 * 1. Hero 区域：标题 + 描述 + 操作按钮（左侧），统计小卡片 + 搜索框（右侧）
 * 2. 三列信息卡片：最新固废动态、区域数据图表、固废分类导航
 *
 * 数据来源：
 * - getWasteList()：获取最新固废列表
 * - getOverview()：获取平台总览统计数据
 * - getRegionStats()：京津冀三地对比（柱状图）
 *
 * ⚠️ 本页的柱状图原先写死为 `[128, 86, 242]`，与后端统计接口无关 —— 现改为
 * 使用 `getRegionStats()` 的真实数据，数据为空时显示"暂无地区数据"而不是假数字。
 */
import { ref, onMounted, onUnmounted, nextTick } from 'vue'
import { useRouter } from 'vue-router'
import * as echarts from 'echarts'
import { Search } from '@element-plus/icons-vue'
import { getWasteList, getOverview, getRegionStats } from '@/api/public'
import EmptyState from '@/components/EmptyState.vue'

/** 路由实例 */
const router = useRouter()

/** 搜索关键词 */
const keyword = ref('')

/** 最新固废列表 */
const wasteList = ref([])

/** 区域图表 DOM 引用 */
const regionChartRef = ref(null)

/** 京津冀三地固废发布量 → `[{ region, waste }]`，来自 statistics/region 接口 */
const regionStats = ref([])

/** ECharts 图表实例 */
let chart = null

/**
 * 平台统计数据 —— Hero 右侧四个小卡片
 * 初始值为 '--'，onMounted 后通过 API 填充真实数据
 */
const stats = ref([
  { label: '产生企业', value: '--', icon: '🏭' },
  { label: '处置企业', value: '--', icon: '♻️' },
  { label: '固废信息', value: '--', icon: '📦' },
  { label: '资源化率', value: '--', icon: '📈' }
])

/**
 * 固废分类导航 —— 点击跳转到固废市场并按分类筛选
 */
const categories = ref([
  { id: 1, name: '工业固废', icon: '🏭' },
  { id: 7, name: '建筑垃圾', icon: '🏗️' },
  { id: 11, name: '生活垃圾', icon: '🗑️' },
  { id: 14, name: '危险废物', icon: '☣️' }
])

/**
 * 页面挂载时并行加载数据：
 * - getWasteList()：最新固废列表
 * - getOverview()：平台统计数据
 * 加载完成后初始化 ECharts 并监听窗口 resize
 */
onMounted(async () => {
  // 三个请求互不依赖：用 allSettled，任何一个失败都不影响其它区块渲染
  const [wasteRes, overviewRes, regionRes] = await Promise.allSettled([
    getWasteList({ page: 1, size: 10 }),
    getOverview(),
    getRegionStats()
  ])

  if (wasteRes.status === 'fulfilled') {
    wasteList.value = wasteRes.value.data?.records || []
  }
  if (overviewRes.status === 'fulfilled') {
    const overview = overviewRes.value.data || {}
    stats.value = [
      { label: '产生企业', value: overview.totalProducers + '家', icon: '🏭' },
      { label: '处置企业', value: overview.totalDisposers + '家', icon: '♻️' },
      { label: '固废信息', value: overview.totalWastePublished + '条', icon: '📦' },
      { label: '资源化率', value: (overview.recyclingRate || 0).toFixed(1) + '%', icon: '📈' }
    ]
  }
  if (regionRes.status === 'fulfilled') {
    const rows = regionRes.value.data || []
    regionStats.value = rows.map((row) => ({ region: row.regionName, waste: row.wasteCount }))
  }

  await nextTick()
  initChart()
  window.addEventListener('resize', handleResize)
})

/** 组件卸载时销毁图表实例并移除 resize 监听 */
onUnmounted(() => {
  if (chart) chart.dispose()
  window.removeEventListener('resize', handleResize)
})

/** 初始化京津冀区域 ECharts 柱状图（数据来自 statistics/region，不再写死） */
function initChart() {
  if (!regionChartRef.value) return
  chart = echarts.init(regionChartRef.value)
  chart.setOption({
    tooltip: { trigger: 'axis' },
    grid: { top: 10, right: 10, bottom: 20, left: 40 },
    xAxis: { type: 'category', data: regionStats.value.map(r => r.region), axisLabel: { fontSize: 11 } },
    yAxis: { type: 'value', show: false, minInterval: 1 },
    series: [{
      type: 'bar',
      data: regionStats.value.map((r, index) => ({
        value: r.waste,
        itemStyle: { color: ['#2D8A56', '#3CA96A', '#5BBD85'][index] || '#5BBD85' }
      })),
      barWidth: 24,
      itemStyle: { borderRadius: [4, 4, 0, 0] }
    }]
  })
}

/** 窗口 resize 时重新渲染图表 */
function handleResize() { if (chart) chart.resize() }

/** 搜索 —— 跳转到固废市场页面并携带关键词参数 */
function search() { router.push({ path: '/waste-list', query: { keyword: keyword.value } }) }

/** 按分类搜索 —— 跳转到固废市场页面并按分类 ID 筛选 */
function searchByCategory(categoryId) { router.push({ path: '/waste-list', query: { categoryId } }) }
</script>

<style scoped>
.portal-home { max-width: 1200px; margin: 0 auto; padding: 0 24px; }

.hero-section {
  display: grid;
  grid-template-columns: 2fr 1fr;
  gap: 24px;
  margin-top: 48px;
  margin-bottom: 32px;
}
.hero-left {
  background: linear-gradient(135deg, #0d4a2b 0%, #1b6d3f 50%, #2d8a56 100%);
  border-radius: 12px;
  padding: 48px 40px;
  color: #fff;
  display: flex;
  flex-direction: column;
  justify-content: center;
}
.hero-title { font-size: 28px; font-weight: 700; margin-bottom: 8px; }
.hero-desc { font-size: 15px; opacity: 0.9; line-height: 1.6; margin-bottom: 24px; }
.hero-actions { display: flex; gap: 8px; }
.btn-outline {
  background: rgba(255, 255, 255, 0.15) !important;
  border: 1px solid rgba(255, 255, 255, 0.3) !important;
  color: #fff !important;
}
.btn-outline:hover { background: rgba(255, 255, 255, 0.25) !important; }

.hero-right { display: flex; flex-direction: column; gap: 16px; }
.stats-grid { display: grid; grid-template-columns: 1fr 1fr; gap: 8px; }
.mini-stat {
  background: #fff;
  border-radius: 8px;
  padding: 16px;
  display: flex;
  align-items: center;
  gap: 8px;
  box-shadow: 0 1px 3px rgba(0,0,0,0.06);
}
.mini-stat-icon { font-size: 28px; }
.mini-stat-value { font-size: 18px; font-weight: 700; color: var(--color-primary-dark); display: block; }
.mini-stat-label { font-size: 11px; color: var(--text-secondary); }
.hero-search { margin-top: auto; }

.info-section { margin-bottom: 48px; }
.info-grid { display: grid; grid-template-columns: repeat(3, 1fr); gap: 16px; }
.info-card { border-radius: 8px; }
.card-header { display: flex; justify-content: space-between; align-items: center; }

.dynamic-list { display: flex; flex-direction: column; gap: 4px; }
.dynamic-item {
  display: flex; justify-content: space-between; align-items: center;
  padding: 8px 0; border-bottom: 1px solid var(--border-color); cursor: pointer;
  font-size: 13px; transition: color 0.15s ease;
}
.dynamic-item:hover { color: var(--color-primary); }
.dynamic-city { color: var(--text-secondary); font-size: 12px; }

.category-tags { display: flex; flex-wrap: wrap; gap: 8px; }
.category-tag {
  display: flex; align-items: center; gap: 6px;
  background: var(--color-primary-bg); color: var(--color-primary-dark);
  padding: 10px 16px; border-radius: 9999px; cursor: pointer;
  font-size: 14px; transition: all 0.15s ease;
}
.category-tag:hover { background: var(--color-primary); color: #fff; }
.tag-emoji { font-size: 20px; }
</style>

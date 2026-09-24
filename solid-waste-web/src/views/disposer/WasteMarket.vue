<template>
  <div class="waste-market page-container">
    <PageHeader title="固废市场" description="浏览可处置的固废信息" />

    <!-- 筛选区域 -->
    <el-card style="margin-top:16px;margin-bottom:16px">
      <el-form :inline="true" :model="filters">
        <el-form-item label="固废分类">
          <el-select v-model="filters.categoryId" placeholder="全部分类" clearable class="filter-select">
            <el-option v-for="c in categories" :key="c.id" :label="c.name" :value="c.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="所在城市">
          <el-select v-model="filters.city" placeholder="全部城市" clearable class="filter-select">
            <el-option v-for="c in cities" :key="c" :label="c" :value="c" />
          </el-select>
        </el-form-item>
        <el-form-item label="危害等级">
          <el-select v-model="filters.hazardLevel" placeholder="全部等级" clearable class="filter-select">
            <el-option label="普通" :value="1" />
            <el-option label="中危" :value="2" />
            <el-option label="高危" :value="3" />
          </el-select>
        </el-form-item>
        <el-form-item label="关键词">
          <el-input v-model="filters.keyword" placeholder="搜索固废名称" clearable style="width:180px" />
        </el-form-item>
        <el-form-item>
          <el-button type="success" @click="doSearch">查询</el-button>
          <el-button @click="resetFilters">重置</el-button>
        </el-form-item>
      </el-form>
    </el-card>

    <!-- 固废列表 -->
    <SkeletonTable v-if="loading" :rows="5" />
    <template v-else>
    <el-card>
      <el-table :data="tableData" stripe>
        <el-table-column prop="wasteName" label="固废名称" min-width="160" />
        <el-table-column prop="categoryName" label="分类" width="100" align="center" />
        <el-table-column prop="quantity" label="数量(吨)" width="100" align="center" />
        <el-table-column prop="enterpriseCity" label="所在城市" width="100" align="center" />
        <el-table-column prop="hazardLevel" label="危害等级" width="100" align="center">
          <template #default="{ row }">
            <el-tag :type="row.hazardLevel === 3 ? 'danger' : row.hazardLevel === 2 ? 'warning' : 'info'">
              {{ hazardText(row.hazardLevel) }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="publishTime" label="发布时间" width="180" align="center" />
        <el-table-column label="操作" width="160" fixed="right" align="center">
          <template #default="{ row }">
            <el-button type="success" link @click="$router.push(`/waste/${row.id}`)">详情</el-button>
            <el-button type="primary" link @click="$router.push(`/disposer/plan/${row.id}`)">
              制定方案
            </el-button>
          </template>
        </el-table-column>
      </el-table>

      <EmptyState v-if="tableData.length === 0" description="暂无固废信息" />

      <div class="pagination-wrap" v-if="total > 0">
        <el-pagination
          v-model:current-page="page"
          v-model:page-size="size"
          :total="total"
          layout="total, prev, pager, next"
          @change="loadData"
        />
      </div>
    </el-card>
    </template>
  </div>
</template>

<script setup>
/**
 * 处置企业固废市场 —— 浏览可处置的固废信息
 *
 * 功能：
 * - 多条件筛选：固废分类、所在城市、危害等级、关键词
 * - 列表展示固废信息
 * - 制定方案：跳转到 /disposer/plan/:wasteId
 * - 分页
 */
import { ref, reactive, onMounted } from 'vue'
import { browseMarket } from '../../api/disposer'
import PageHeader from '@/components/PageHeader.vue'
import SkeletonTable from '@/components/SkeletonTable.vue'
import EmptyState from '@/components/EmptyState.vue'

/** 列表加载状态 */
const loading = ref(false)

/** 固废列表数据 */
const tableData = ref([])

/** 分页参数 */
const page = ref(1)
const size = ref(10)
const total = ref(0)

/** 筛选条件 */
const filters = reactive({
  categoryId: null,
  city: '',
  hazardLevel: '',
  keyword: ''
})

const categories = [
  { id: 1, name: '工业固废' },
  { id: 7, name: '建筑垃圾' },
  { id: 11, name: '生活垃圾' },
  { id: 14, name: '危险废物' }
]

const cities = ['北京市','天津市','石家庄市','唐山市','保定市','邯郸市','廊坊市','沧州市','邢台市','衡水市','秦皇岛市','张家口市','承德市']

onMounted(() => { loadData() })

async function loadData() {
  loading.value = true
  try {
    const params = { page: page.value, size: size.value }
    if (filters.categoryId) params.categoryId = filters.categoryId
    if (filters.city) params.city = filters.city
    if (filters.hazardLevel) params.hazardLevel = filters.hazardLevel
    if (filters.keyword) params.keyword = filters.keyword
    const res = await browseMarket(params)
    tableData.value = res.data?.records || []
    total.value = res.data?.total || 0
  } catch (e) { /* ignore */ }
  finally { loading.value = false }
}

function doSearch() {
  page.value = 1
  loadData()
}

function resetFilters() {
  Object.assign(filters, { categoryId: null, city: '', hazardLevel: '', keyword: '' })
  doSearch()
}

/** 危害等级文本映射 */
function hazardText(level) {
  const map = { 1: '普通', 2: '中危', 3: '高危' }
  return map[level] || '普通'
}
</script>

<style scoped>
.waste-market h3 { font-size: 20px; color: #303133; }
.subtitle { color: #909399; margin-top: 4px; }
/*
 * 三个筛选下拉必须给定宽度：
 * el-select 的默认宽度是 100%，而 :inline 表单里表单项会收缩到内容宽度，
 * 于是下拉框会被压成一小截（只够放下 placeholder 的首字），几个框宽窄还不一致。
 * 这里统一成与右侧关键词输入框相同的 180px。
 */
.filter-select { width: 180px; }
.pagination-wrap { margin-top: 16px; display: flex; justify-content: flex-end; }
</style>

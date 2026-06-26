<template>
  <div class="waste-list-page page-container">
    <PageHeader title="固废市场" description="浏览京津冀地区所有发布的固废信息">
      <template #extra>
        <el-button type="primary" @click="doSearch">查询</el-button>
      </template>
    </PageHeader>

    <el-card class="filter-card" shadow="never">
      <div class="filter-row">
        <el-input v-model="filters.keyword" placeholder="搜索固废名称" clearable style="width:220px" @change="doSearch" />
        <el-select v-model="filters.categoryId" placeholder="固废分类" clearable style="width:160px" @change="doSearch">
          <el-option v-for="c in categories" :key="c.id" :label="c.name" :value="c.id" />
        </el-select>
        <el-select v-model="filters.city" placeholder="所在城市" clearable style="width:140px" @change="doSearch">
          <el-option v-for="city in cities" :key="city" :label="city" :value="city" />
        </el-select>
      </div>
    </el-card>

    <SkeletonTable v-if="loading" :rows="6" />
    <EmptyState v-else-if="tableData.length === 0" description="暂无固废信息，请调整筛选条件" />
    <el-card v-else shadow="never" class="table-card">
      <el-table :data="tableData" stripe highlight-current-row @row-click="goDetail" class="clickable-table">
        <el-table-column prop="wasteName" label="固废名称" min-width="180" />
        <el-table-column prop="categoryName" label="分类" width="120" align="center" />
        <el-table-column prop="quantity" label="数量(吨)" width="100" align="center" />
        <el-table-column prop="enterpriseName" label="产生企业" min-width="180" />
        <el-table-column prop="enterpriseCity" label="所在城市" width="100" align="center" />
        <el-table-column prop="publishTime" label="发布时间" width="180" align="center" />
        <el-table-column label="操作" width="100" align="center">
          <template #default="{ row }">
            <el-button type="primary" link @click.stop="$router.push(`/waste/${row.id}`)">详情</el-button>
          </template>
        </el-table-column>
      </el-table>
      <div class="pagination-wrap">
        <el-pagination
          v-model:current-page="pagination.page"
          v-model:page-size="pagination.size"
          :total="pagination.total"
          :page-sizes="[10, 20, 50]"
          layout="total, sizes, prev, pager, next"
          @change="loadData"
        />
      </div>
    </el-card>
  </div>
</template>

<script setup>
import { ref, reactive, onMounted } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { getWasteList } from '@/api/public'
import PageHeader from '@/components/PageHeader.vue'
import SkeletonTable from '@/components/SkeletonTable.vue'
import EmptyState from '@/components/EmptyState.vue'

const route = useRoute()
const router = useRouter()
const loading = ref(false)
const tableData = ref([])

const cities = ['北京市', '天津市', '石家庄市', '唐山市', '保定市', '邯郸市', '廊坊市', '沧州市', '邢台市', '衡水市', '秦皇岛市', '张家口市', '承德市']

const categories = ref([
  { id: 1, name: '工业固废' }, { id: 7, name: '建筑垃圾' },
  { id: 11, name: '生活垃圾' }, { id: 14, name: '危险废物' }
])

const filters = reactive({ keyword: '', categoryId: null, city: '' })
const pagination = reactive({ page: 1, size: 10, total: 0 })

onMounted(() => {
  if (route.query.keyword) filters.keyword = route.query.keyword
  if (route.query.categoryId) filters.categoryId = Number(route.query.categoryId)
  if (route.query.city) filters.city = route.query.city
  loadData()
})

async function loadData() {
  loading.value = true
  try {
    const res = await getWasteList({ ...filters, page: pagination.page, size: pagination.size })
    tableData.value = res.data?.records || []
    pagination.total = res.data?.total || 0
  } catch { /* handled */ }
  finally { loading.value = false }
}

function doSearch() { pagination.page = 1; loadData() }
function goDetail(row) { router.push(`/waste/${row.id}`) }
</script>

<style scoped>
.waste-list-page { padding-top: 24px; }
.filter-card { margin-bottom: 16px; border-radius: 8px; }
.filter-row { display: flex; gap: 8px; flex-wrap: wrap; align-items: center; }
.table-card { border-radius: 8px; }
.pagination-wrap { margin-top: 16px; display: flex; justify-content: flex-end; }
.clickable-table { cursor: pointer; }
</style>

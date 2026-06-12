<template>
  <div class="waste-list-page">
    <!-- 顶部导航 -->
    <header class="header">
      <div class="header-inner">
        <router-link to="/" class="logo">京津冀典型固废综合管理系统</router-link>
        <nav class="nav">
          <router-link to="/">首页</router-link>
          <router-link to="/waste-list">固废市场</router-link>
          <router-link to="/login">登录</router-link>
          <router-link to="/register" class="btn-register">注册</router-link>
        </nav>
      </div>
    </header>

    <!-- 筛选区域 -->
    <div class="filter-bar">
      <div class="filter-inner">
        <el-input v-model="filters.keyword" placeholder="搜索固废名称" clearable style="width:220px" @change="doSearch" />
        <el-select v-model="filters.categoryId" placeholder="固废分类" clearable style="width:160px" @change="doSearch">
          <el-option v-for="c in categories" :key="c.id" :label="c.name" :value="c.id" />
        </el-select>
        <el-select v-model="filters.city" placeholder="所在城市" clearable style="width:140px" @change="doSearch">
          <el-option label="北京市" value="北京市" />
          <el-option label="天津市" value="天津市" />
          <el-option label="石家庄市" value="石家庄市" />
          <el-option label="唐山市" value="唐山市" />
          <el-option label="保定市" value="保定市" />
          <el-option label="邯郸市" value="邯郸市" />
          <el-option label="廊坊市" value="廊坊市" />
          <el-option label="沧州市" value="沧州市" />
          <el-option label="邢台市" value="邢台市" />
          <el-option label="衡水市" value="衡水市" />
          <el-option label="秦皇岛市" value="秦皇岛市" />
          <el-option label="张家口市" value="张家口市" />
          <el-option label="承德市" value="承德市" />
        </el-select>
        <el-button type="primary" @click="doSearch">查询</el-button>
      </div>
    </div>

    <!-- 固废列表 -->
    <div class="main-content">
      <el-table :data="tableData" stripe v-loading="loading" highlight-current-row @row-click="goDetail" class="clickable-table">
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
    </div>
  </div>
</template>

<script setup>
import { ref, reactive, onMounted } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { getWasteList } from '../api/public'

const route = useRoute()
const router = useRouter()
const loading = ref(false)
const tableData = ref([])

const categories = ref([
  { id: 1, name: '工业固废' },
  { id: 7, name: '建筑垃圾' },
  { id: 11, name: '生活垃圾' },
  { id: 14, name: '危险废物' }
])

const filters = reactive({
  keyword: '',
  categoryId: null,
  city: ''
})

const pagination = reactive({
  page: 1,
  size: 10,
  total: 0
})

onMounted(() => {
  // 从路由参数初始化筛选条件
  if (route.query.keyword) filters.keyword = route.query.keyword
  if (route.query.categoryId) filters.categoryId = Number(route.query.categoryId)
  if (route.query.city) filters.city = route.query.city
  loadData()
})

async function loadData() {
  loading.value = true
  try {
    const res = await getWasteList({
      ...filters,
      page: pagination.page,
      size: pagination.size
    })
    tableData.value = res.data?.records || []
    pagination.total = res.data?.total || 0
  } catch (e) {
    // 错误已在拦截器中处理
  } finally {
    loading.value = false
  }
}

function doSearch() {
  pagination.page = 1
  loadData()
}

function goDetail(row) {
  router.push(`/waste/${row.id}`)
}
</script>

<style scoped>
.waste-list-page { min-height: 100vh; background: #f5f7fa; }
.header { background: #fff; box-shadow: 0 2px 8px rgba(0,0,0,0.06); }
.header-inner { max-width: 1200px; margin: 0 auto; display: flex; justify-content: space-between; align-items: center; padding: 0 20px; height: 60px; }
.logo { font-size: 18px; font-weight: bold; color: #303133; }
.nav { display: flex; gap: 24px; align-items: center; }
.nav a { color: #606266; font-size: 14px; }
.nav a:hover { color: #409EFF; }
.btn-register { background: #409EFF; color: #fff !important; padding: 8px 20px; border-radius: 6px; }
.filter-bar { background: #fff; border-bottom: 1px solid #ebeef5; padding: 16px 0; }
.filter-inner { max-width: 1200px; margin: 0 auto; padding: 0 20px; display: flex; gap: 12px; flex-wrap: wrap; align-items: center; }
.main-content { max-width: 1200px; margin: 20px auto; padding: 20px; background: #fff; border-radius: 8px; }
.pagination-wrap { margin-top: 20px; display: flex; justify-content: flex-end; }
.clickable-table { cursor: pointer; }
</style>

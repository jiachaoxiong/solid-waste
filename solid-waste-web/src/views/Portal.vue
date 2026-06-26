<template>
  <div class="portal">
    <!-- 顶部导航 -->
    <header class="header">
      <div class="header-inner">
        <div class="logo">京津冀典型固废综合管理系统</div>
        <nav class="nav">
          <router-link to="/">首页</router-link>
          <router-link to="/waste-list">固废市场</router-link>
          <template v-if="isLoggedIn">
            <el-dropdown @command="handleUserCmd">
              <span class="user-info">{{ userInfo?.username || '用户' }} <el-icon><ArrowDown /></el-icon></span>
              <template #dropdown>
                <el-dropdown-menu>
                  <el-dropdown-item command="dashboard">进入工作台</el-dropdown-item>
                  <el-dropdown-item command="logout">退出登录</el-dropdown-item>
                </el-dropdown-menu>
              </template>
            </el-dropdown>
          </template>
          <template v-else>
            <router-link to="/login">登录</router-link>
            <router-link to="/register" class="btn-register">注册</router-link>
          </template>
        </nav>
      </div>
    </header>

    <!-- 搜索区域 -->
    <section class="hero">
      <h1>京津冀固废资源化利用平台</h1>
      <p>连接固废产生企业与处置企业，推动固废资源化高效利用</p>
      <div class="search-box">
        <el-input v-model="keyword" placeholder="搜索固废名称、企业名称..." size="large" @keyup.enter="search">
          <template #append>
            <el-button type="primary" @click="search">搜索</el-button>
          </template>
        </el-input>
      </div>
    </section>

    <!-- 数据概览 -->
    <section class="stats">
      <div class="stat-item" v-for="s in stats" :key="s.label">
        <div class="stat-value">{{ s.value }}</div>
        <div class="stat-label">{{ s.label }}</div>
      </div>
    </section>

    <!-- 固废分类 -->
    <section class="section">
      <h2>固废分类</h2>
      <div class="category-grid">
        <div class="category-item" v-for="c in categories" :key="c.id" @click="searchByCategory(c.id)">
          <div class="category-icon">{{ c.icon }}</div>
          <div class="category-name">{{ c.name }}</div>
        </div>
      </div>
    </section>

    <!-- 最新固废列表 -->
    <section class="section">
      <h2>最新固废信息</h2>
      <el-table :data="wasteList" stripe v-loading="loading">
        <el-table-column prop="wasteName" label="固废名称" />
        <el-table-column prop="categoryName" label="分类" width="120" />
        <el-table-column prop="quantity" label="数量(吨)" width="100" />
        <el-table-column prop="enterpriseCity" label="所在城市" width="100" />
        <el-table-column prop="publishTime" label="发布时间" width="180" />
        <el-table-column label="操作" width="100">
          <template #default="{ row }">
            <el-button type="primary" link @click="$router.push(`/waste/${row.id}`)">详情</el-button>
          </template>
        </el-table-column>
      </el-table>
    </section>

    <!-- 底部 -->
    <footer class="footer">
      <p>京津冀典型固废综合管理系统 &copy; 2026 版权所有</p>
    </footer>

    <!-- AI 智能客服 -->
    <AiChatWidget />
  </div>
</template>

<script setup>
import { ref, onMounted, computed } from 'vue'
import { useRouter } from 'vue-router'
import { getWasteList, getOverview } from '../api/public'
import { getUserInfo, isLoggedIn, logout } from '../utils/auth'
import AiChatWidget from './components/AiChatWidget.vue'

const router = useRouter()
const keyword = ref('')
const loading = ref(false)
const wasteList = ref([])
const userInfo = computed(() => getUserInfo())
const loggedIn = computed(() => isLoggedIn())

const stats = ref([
  { label: '产生企业', value: '--' },
  { label: '处置企业', value: '--' },
  { label: '固废信息', value: '--' },
  { label: '资源化率', value: '--' }
])
const categories = ref([
  { id: 1, name: '工业固废', icon: '' },
  { id: 7, name: '建筑垃圾', icon: '' },
  { id: 11, name: '生活垃圾', icon: '' },
  { id: 14, name: '危险废物', icon: '' }
])

onMounted(async () => {
  loading.value = true
  try {
    const [wasteRes, overviewRes] = await Promise.all([
      getWasteList({ page: 1, size: 10 }),
      getOverview()
    ])
    wasteList.value = wasteRes.data?.records || []
    if (overviewRes.data) {
      stats.value = [
        { label: '产生企业', value: overviewRes.data.totalProducers + '家' },
        { label: '处置企业', value: overviewRes.data.totalDisposers + '家' },
        { label: '固废信息', value: overviewRes.data.totalWastePublished + '条' },
        { label: '资源化率', value: (overviewRes.data.recyclingRate || 0).toFixed(1) + '%' }
      ]
    }
  } catch (e) {
    // 忽略加载错误
  } finally {
    loading.value = false
  }
})

function search() {
  router.push({ path: '/waste-list', query: { keyword: keyword.value } })
}

function searchByCategory(categoryId) {
  router.push({ path: '/waste-list', query: { categoryId } })
}

function handleUserCmd(command) {
  if (command === 'logout') {
    logout()
  } else if (command === 'dashboard') {
    const role = userInfo.value?.role
    if (role === 'PRODUCER') router.push('/producer')
    else if (role === 'DISPOSER') router.push('/disposer')
    else if (role === 'ADMIN') router.push('/admin')
  }
}
</script>

<style scoped>
.portal { min-height: 100vh; display: flex; flex-direction: column; }
.header { background: #fff; box-shadow: 0 2px 8px rgba(0,0,0,0.06); position: sticky; top: 0; z-index: 100; }
.header-inner { max-width: 1200px; margin: 0 auto; display: flex; justify-content: space-between; align-items: center; padding: 0 20px; height: 60px; }
.logo { font-size: 18px; font-weight: bold; color: #303133; }
.nav { display: flex; gap: 24px; align-items: center; }
.nav a { color: #606266; font-size: 14px; }
.nav a:hover { color: #409EFF; }
.btn-register { background: #409EFF; color: #fff !important; padding: 8px 20px; border-radius: 6px; }
.user-info { color: #409EFF; cursor: pointer; font-size: 14px; }
.hero { background: linear-gradient(135deg, #667eea 0%, #764ba2 100%); color: #fff; text-align: center; padding: 80px 20px; }
.hero h1 { font-size: 36px; margin-bottom: 12px; }
.hero p { font-size: 16px; opacity: 0.9; margin-bottom: 30px; }
.search-box { max-width: 600px; margin: 0 auto; }
.stats { max-width: 1000px; margin: -40px auto 0; display: grid; grid-template-columns: repeat(4, 1fr); gap: 20px; padding: 0 20px; position: relative; z-index: 2; }
.stat-item { background: #fff; border-radius: 10px; padding: 24px; text-align: center; box-shadow: 0 4px 16px rgba(0,0,0,0.1); }
.stat-value { font-size: 28px; font-weight: bold; color: #409EFF; }
.stat-label { font-size: 14px; color: #909399; margin-top: 4px; }
.section { max-width: 1200px; margin: 40px auto; padding: 0 20px; width: 100%; }
.section h2 { font-size: 20px; margin-bottom: 20px; color: #303133; }
.category-grid { display: grid; grid-template-columns: repeat(4, 1fr); gap: 16px; }
.category-item { text-align: center; padding: 24px; background: #fff; border-radius: 10px; cursor: pointer; transition: all 0.3s; box-shadow: 0 2px 8px rgba(0,0,0,0.06); }
.category-item:hover { transform: translateY(-2px); box-shadow: 0 4px 16px rgba(0,0,0,0.12); }
.category-icon { font-size: 36px; margin-bottom: 8px; }
.category-name { font-size: 14px; color: #606266; }
.footer { background: #303133; color: #909399; text-align: center; padding: 24px; margin-top: auto; font-size: 14px; }
</style>

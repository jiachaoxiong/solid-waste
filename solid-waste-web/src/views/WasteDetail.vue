<template>
  <div class="waste-detail-page">
    <header class="header">
      <div class="header-inner">
        <router-link to="/" class="logo">京津冀典型固废综合管理系统</router-link>
        <nav class="nav">
          <router-link to="/">首页</router-link>
          <router-link to="/waste-list">固废市场</router-link>
        </nav>
      </div>
    </header>

    <div class="detail-container" v-loading="loading">
      <el-breadcrumb separator="/" style="margin-bottom:20px">
        <el-breadcrumb-item :to="{ path: '/' }">首页</el-breadcrumb-item>
        <el-breadcrumb-item :to="{ path: '/waste-list' }">固废市场</el-breadcrumb-item>
        <el-breadcrumb-item>固废详情</el-breadcrumb-item>
      </el-breadcrumb>

      <template v-if="detail">
        <el-card class="info-card">
          <template #header>
            <div class="card-header">
              <h2>{{ detail.wasteName }}</h2>
              <el-tag :type="hazardTagType">{{ hazardText(detail.hazardLevel) }}</el-tag>
            </div>
          </template>
          <el-descriptions :column="2" border>
            <el-descriptions-item label="固废名称">{{ detail.wasteName }}</el-descriptions-item>
            <el-descriptions-item label="固废分类">{{ detail.categoryName }}</el-descriptions-item>
            <el-descriptions-item label="数量(吨)">{{ detail.quantity }}</el-descriptions-item>
            <el-descriptions-item label="危害等级">{{ hazardText(detail.hazardLevel) }}</el-descriptions-item>
            <el-descriptions-item label="产生企业">{{ detail.enterpriseName }}</el-descriptions-item>
            <el-descriptions-item label="所在城市">{{ detail.enterpriseCity }}</el-descriptions-item>
            <el-descriptions-item label="存放地址">{{ detail.storageAddress || '--' }}</el-descriptions-item>
            <el-descriptions-item label="发布时间">{{ detail.publishTime }}</el-descriptions-item>
            <el-descriptions-item label="固废成分" :span="2">{{ detail.composition || '--' }}</el-descriptions-item>
            <el-descriptions-item label="备注说明" :span="2">{{ detail.description || '暂无备注' }}</el-descriptions-item>
          </el-descriptions>
        </el-card>

        <el-card class="enterprise-card" style="margin-top:20px">
          <template #header>
            <span>产生企业信息</span>
          </template>
          <el-descriptions :column="2" border>
            <el-descriptions-item label="企业名称">{{ detail.enterpriseName }}</el-descriptions-item>
            <el-descriptions-item label="信用代码">{{ detail.creditCode || '--' }}</el-descriptions-item>
            <el-descriptions-item label="企业地址">{{ detail.enterpriseAddress || '--' }}</el-descriptions-item>
            <el-descriptions-item label="联系电话">{{ detail.contactPhone || '--' }}</el-descriptions-item>
          </el-descriptions>
          <div style="margin-top:16px">
            <el-button type="primary" @click="$router.push(`/enterprise/producer/${detail.enterpriseId}`)">
              查看企业详情
            </el-button>
          </div>
        </el-card>
      </template>

      <el-empty v-else-if="!loading" description="未找到该固废信息" />
    </div>
  </div>
</template>

<script setup>
import { ref, computed, onMounted } from 'vue'
import { useRoute } from 'vue-router'
import { getWasteDetail } from '../api/public'

const route = useRoute()
const loading = ref(false)
const detail = ref(null)

/** 危害等级标签颜色 */
const hazardTagType = computed(() => {
  const level = detail.value?.hazardLevel
  if (level === 3) return 'danger'
  if (level === 2) return 'warning'
  return 'info'
})

/** 危害等级文本映射 */
function hazardText(level) {
  const map = { 1: '普通', 2: '中危', 3: '高危' }
  return map[level] || '普通'
}

onMounted(async () => {
  loading.value = true
  try {
    const res = await getWasteDetail(route.params.id)
    detail.value = res.data
  } catch (e) {
    // 错误已在拦截器中处理
  } finally {
    loading.value = false
  }
})
</script>

<style scoped>
.waste-detail-page { min-height: 100vh; background: #f5f7fa; }
.header { background: #fff; box-shadow: 0 2px 8px rgba(0,0,0,0.06); }
.header-inner { max-width: 1200px; margin: 0 auto; display: flex; justify-content: space-between; align-items: center; padding: 0 20px; height: 60px; }
.logo { font-size: 18px; font-weight: bold; color: #303133; }
.nav { display: flex; gap: 24px; align-items: center; }
.nav a { color: #606266; font-size: 14px; }
.nav a:hover { color: #409EFF; }
.detail-container { max-width: 1000px; margin: 24px auto; padding: 0 20px; }
.info-card .card-header { display: flex; justify-content: space-between; align-items: center; }
.info-card .card-header h2 { font-size: 20px; color: #303133; }
</style>

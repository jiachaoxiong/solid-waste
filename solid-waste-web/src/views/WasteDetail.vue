<template>
  <div class="waste-detail-page page-container">
    <PageHeader :title="detail?.wasteName || '固废详情'" description="固废信息详细内容" />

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
/**
 * 固废详情页面 —— 展示固废的详细信息
 *
 * 页面内容：
 * - 面包屑导航：首页 > 固废市场 > 固废详情
 * - 固废基本信息：名称、分类、数量、危害等级、产生企业、存放地址等
 * - 产生企业信息卡片：企业名称、信用代码、地址、电话
 */
import { ref, computed, onMounted } from 'vue'
import { useRoute } from 'vue-router'
import { getWasteDetail } from '../api/public'
import PageHeader from '@/components/PageHeader.vue'

const route = useRoute()

/** 页面加载状态 */
const loading = ref(false)

/** 固废详情数据 */
const detail = ref(null)

/**
 * 危害等级对应的 Element Plus Tag 类型
 * 高危险(3) → danger 红色, 中危(2) → warning 橙色, 普通(1) → info 灰色
 */
const hazardTagType = computed(() => {
  const level = detail.value?.hazardLevel
  if (level === 3) return 'danger'
  if (level === 2) return 'warning'
  return 'info'
})

/**
 * 危害等级数字转中文文本
 * @param {number} level 危害等级 1-3
 * @returns {string} 中文危害等级描述
 */
function hazardText(level) {
  const map = { 1: '普通', 2: '中危', 3: '高危' }
  return map[level] || '普通'
}

/** 挂载时根据路由参数 id 加载固废详情 */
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

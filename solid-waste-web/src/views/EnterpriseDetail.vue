<template>
  <div class="enterprise-detail-page page-container">
    <PageHeader :title="enterprise?.name || '企业详情'" description="企业详细信息" />

    <div class="detail-container" v-loading="loading">
      <el-breadcrumb separator="/" style="margin-bottom:20px">
        <el-breadcrumb-item :to="{ path: '/' }">首页</el-breadcrumb-item>
        <el-breadcrumb-item>企业详情</el-breadcrumb-item>
      </el-breadcrumb>

      <template v-if="enterprise">
        <el-card class="info-card">
          <template #header>
            <div class="card-header">
              <h2>{{ enterprise.name }}</h2>
              <!-- type 必须是 primary/success/info/warning/danger 之一：传空串会触发 Element Plus 校验警告 -->
              <el-tag :type="enterprise.type === 'PRODUCER' ? 'primary' : 'success'">
                {{ enterprise.type === 'PRODUCER' ? '产生企业' : '处置企业' }}
              </el-tag>
            </div>
          </template>

          <el-descriptions :column="2" border>
            <el-descriptions-item label="企业名称">{{ enterprise.name }}</el-descriptions-item>
            <el-descriptions-item label="企业类型">
              {{ enterprise.type === 'PRODUCER' ? '固废产生企业' : '固废处置企业' }}
            </el-descriptions-item>
            <el-descriptions-item label="信用代码">{{ enterprise.creditCode || '--' }}</el-descriptions-item>
            <el-descriptions-item label="行业类型">{{ enterprise.industryType || '--' }}</el-descriptions-item>
            <el-descriptions-item label="所在地区">{{ enterprise.province || '' }} {{ enterprise.city || '' }}</el-descriptions-item>
            <el-descriptions-item label="详细地址">{{ enterprise.address || '--' }}</el-descriptions-item>
            <el-descriptions-item label="联系人">{{ enterprise.contactPerson || '--' }}</el-descriptions-item>
            <el-descriptions-item label="联系电话">{{ enterprise.contactPhone || '--' }}</el-descriptions-item>
            <el-descriptions-item label="企业简介" :span="2">{{ enterprise.description || '暂无简介' }}</el-descriptions-item>
          </el-descriptions>
        </el-card>

        <!-- 处置企业额外信息 -->
        <el-card v-if="enterprise.type === 'DISPOSER'" class="disposer-card" style="margin-top:20px">
          <template #header><span>处置能力信息</span></template>
          <el-descriptions :column="2" border>
            <el-descriptions-item label="可处置固废类型">{{ enterprise.wasteTypes || '--' }}</el-descriptions-item>
            <el-descriptions-item label="年处置能力(吨)">{{ enterprise.annualCapacity || '--' }}</el-descriptions-item>
            <el-descriptions-item label="处置方式">{{ enterprise.disposalMethod || '--' }}</el-descriptions-item>
            <el-descriptions-item label="资质证书">{{ enterprise.qualification || '--' }}</el-descriptions-item>
          </el-descriptions>
        </el-card>

        <!-- 产生企业已发布固废列表 -->
        <el-card v-if="enterprise.type === 'PRODUCER'" style="margin-top:20px">
          <template #header><span>该企业发布的固废信息</span></template>
          <el-table :data="wasteList" stripe>
            <el-table-column prop="wasteName" label="固废名称" />
            <el-table-column prop="categoryName" label="分类" width="120" />
            <el-table-column prop="quantity" label="数量(吨)" width="100" />
            <el-table-column prop="publishTime" label="发布时间" width="180" />
            <el-table-column label="操作" width="100">
              <template #default="{ row }">
                <el-button type="primary" link @click="$router.push(`/waste/${row.id}`)">查看</el-button>
              </template>
            </el-table-column>
          </el-table>
        </el-card>
      </template>

      <el-empty v-else-if="!loading" description="未找到该企业信息" />
    </div>
  </div>
</template>

<script setup>
/**
 * 企业详情页面 —— 展示企业基本信息和处置能力
 *
 * 路由参数：
 * - type：企业类型（producer 产生企业 | disposer 处置企业）
 * - id：企业 ID
 *
 * 页面内容：
 * - 企业基本信息（名称、类型、信用代码、行业类型、地址、联系方式）
 * - 处置企业额外展示：可处置固废类型、年处置能力、处置方式、资质
 * - 产生企业额外展示：该企业已发布的固废列表
 */
import { ref, onMounted } from 'vue'
import { useRoute } from 'vue-router'
import { getWasteList } from '../api/public'
import request from '../utils/request'
import PageHeader from '@/components/PageHeader.vue'

const route = useRoute()

/** 页面加载状态 */
const loading = ref(false)

/** 企业详情数据 */
const enterprise = ref(null)

/** 该企业发布的固废列表（仅产生企业） */
const wasteList = ref([])

/** 挂载时根据路由参数加载企业详情，产生企业同时加载其固废列表 */
onMounted(async () => {
  loading.value = true
  try {
    const typeName = route.params.type  // 'producer' | 'disposer'
    const id = route.params.id

    // 获取企业详情
    const res = await request.get(`/public/enterprise/${typeName}/${id}`)
    enterprise.value = res.data

    // 如果是产生企业，同时获取其固废列表
    if (typeName === 'producer') {
      const wasteRes = await getWasteList({ enterpriseId: id, page: 1, size: 10 })
      wasteList.value = wasteRes.data?.records || []
    }
  } catch (e) {
    // 错误已在拦截器中处理
  } finally {
    loading.value = false
  }
})
</script>

<style scoped>
.enterprise-detail-page { min-height: 100vh; background: #f5f7fa; }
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

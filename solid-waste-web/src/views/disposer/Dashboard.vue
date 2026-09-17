<template>
  <div class="dashboard-page page-container">
    <PageHeader title="工作台" :description="`欢迎回来，${authStore.userInfo?.username || '用户'}`" />

    <el-row :gutter="16">
      <el-col :span="6" v-for="(item, idx) in overviewCards" :key="idx">
        <SkeletonCard v-if="loading" />
        <StatCard v-else :label="item.label" :value="item.value" :icon="item.icon" :bg-color="item.bgColor" :icon-color="item.iconColor" />
      </el-col>
    </el-row>
  </div>
</template>

<script setup>
/**
 * 处置企业工作台 —— 数据概览仪表盘
 *
 * 展示四个统计卡片：待处置固废数量、进行中订单、再生产品、处置方案
 * 数据来自 getOverview() API
 */
import { ref, onMounted } from 'vue'
import { useAuthStore } from '@/stores/useAuthStore'
import PageHeader from '@/components/PageHeader.vue'
import StatCard from '@/components/StatCard.vue'
import SkeletonCard from '@/components/SkeletonCard.vue'
import { getOverview } from '@/api/public'

const authStore = useAuthStore()

/** 数据加载状态 */
const loading = ref(true)

/** 统计卡片数据 */
const overviewCards = ref([
  { label: '待处置固废', value: '--', icon: 'Folder', bgColor: '#e8f5e9', iconColor: '#2D8A56' },
  { label: '进行中订单', value: '--', icon: 'Document', bgColor: '#e8f5e9', iconColor: '#2D8A56' },
  { label: '再生产品', value: '--', icon: 'Goods', bgColor: '#e8f5e9', iconColor: '#2D8A56' },
  { label: '处置方案', value: '--', icon: 'Tickets', bgColor: '#e8f5e9', iconColor: '#2D8A56' }
])

onMounted(async () => {
  try {
    const res = await getOverview()
    if (res.data) {
      overviewCards.value = [
        { label: '待处置固废', value: (res.data.totalWastePublished || 0) + '条', icon: 'Folder', bgColor: '#e8f5e9', iconColor: '#2D8A56' },
        { label: '进行中订单', value: '--', icon: 'Document', bgColor: '#e8f5e9', iconColor: '#2D8A56' },
        { label: '再生产品', value: '--', icon: 'Goods', bgColor: '#e8f5e9', iconColor: '#2D8A56' },
        { label: '处置方案', value: '--', icon: 'Tickets', bgColor: '#e8f5e9', iconColor: '#2D8A56' }
      ]
    }
  } catch { /* use defaults */ }
  finally { loading.value = false }
})
</script>

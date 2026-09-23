<template>
  <div class="dashboard-page page-container">
    <PageHeader title="工作台" :description="`欢迎回来，${authStore.userInfo?.username || '用户'}`" />

    <el-row :gutter="16">
      <el-col :span="6" v-for="(item, idx) in overviewCards" :key="idx">
        <SkeletonCard v-if="loading" />
        <StatCard v-else :label="item.label" :value="item.value" :icon="item.icon" :bg-color="item.bgColor" :icon-color="item.iconColor" />
      </el-col>
    </el-row>

    <!-- 保留原有的其他内容（如果有） -->
  </div>
</template>

<script setup>
/**
 * 产生企业工作台 —— 数据概览仪表盘
 *
 * 四个统计卡片：我的固废数量、进行中订单、已完成订单、合作处置企业数量
 *
 * 数据来源是 getProducerOverview()（**按当前登录企业过滤**），
 * 而不是 `@/api/public` 的 getOverview()（平台级全表计数）。
 * 后者曾被误用在这里，导致没有发布过任何固废的新企业也显示「我的固废 11 条」——
 * 那是全平台的累计发布数，点进「我的固废」列表却是空的。
 *
 * 「进行中订单」「已完成订单」当前仍是写死的 '--'（后端尚未提供对应口径的指标），
 * 属未实现，不要误以为是在加载中。
 */
import { ref, onMounted } from 'vue'
import { useAuthStore } from '@/stores/useAuthStore'
import PageHeader from '@/components/PageHeader.vue'
import StatCard from '@/components/StatCard.vue'
import SkeletonCard from '@/components/SkeletonCard.vue'
import { getProducerOverview } from '@/api/producer'

const authStore = useAuthStore()

/** 数据加载状态 */
const loading = ref(true)

/** 统计卡片数据 —— 初始 '--'，onMounted 后通过 API 填充 */
const overviewCards = ref([
  { label: '我的固废', value: '--', icon: 'Folder', bgColor: '#e8f5e9', iconColor: '#2D8A56' },
  { label: '进行中订单', value: '--', icon: 'Document', bgColor: '#e8f5e9', iconColor: '#2D8A56' },
  { label: '已完成订单', value: '--', icon: 'CircleCheck', bgColor: '#e8f5e9', iconColor: '#2D8A56' },
  { label: '合作处置企业', value: '--', icon: 'OfficeBuilding', bgColor: '#e8f5e9', iconColor: '#2D8A56' }
])

onMounted(async () => {
  try {
    const res = await getProducerOverview()
    if (res.data) {
      overviewCards.value = [
        // 口径：本企业发布的、未下架的固废数（与「我的固废」列表页一致）
        { label: '我的固废', value: (res.data.myWasteCount || 0) + '条', icon: 'Folder', bgColor: '#e8f5e9', iconColor: '#2D8A56' },
        // 未实现：后端暂未提供订单口径指标，保持 '--' 而不是填 0（0 会被误读成"真的没有订单"）
        { label: '进行中订单', value: '--', icon: 'Document', bgColor: '#e8f5e9', iconColor: '#2D8A56' },
        { label: '已完成订单', value: '--', icon: 'CircleCheck', bgColor: '#e8f5e9', iconColor: '#2D8A56' },
        // 口径：与本企业有过处置订单往来的处置企业数（去重、不含已取消）
        { label: '合作处置企业', value: (res.data.partnerDisposers || 0) + '家', icon: 'OfficeBuilding', bgColor: '#e8f5e9', iconColor: '#2D8A56' }
      ]
    }
  } catch { /* use defaults */ }
  finally { loading.value = false }
})
</script>

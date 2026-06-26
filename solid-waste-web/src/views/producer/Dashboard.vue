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
import { ref, onMounted } from 'vue'
import { useAuthStore } from '@/stores/useAuthStore'
import PageHeader from '@/components/PageHeader.vue'
import StatCard from '@/components/StatCard.vue'
import SkeletonCard from '@/components/SkeletonCard.vue'
import { getOverview } from '@/api/public'

const authStore = useAuthStore()
const loading = ref(true)

const overviewCards = ref([
  { label: '我的固废', value: '--', icon: 'Folder', bgColor: '#e8f5e9', iconColor: '#2D8A56' },
  { label: '进行中订单', value: '--', icon: 'Document', bgColor: '#e8f5e9', iconColor: '#2D8A56' },
  { label: '已完成订单', value: '--', icon: 'CircleCheck', bgColor: '#e8f5e9', iconColor: '#2D8A56' },
  { label: '处置企业', value: '--', icon: 'OfficeBuilding', bgColor: '#e8f5e9', iconColor: '#2D8A56' }
])

onMounted(async () => {
  try {
    const res = await getOverview()
    if (res.data) {
      overviewCards.value = [
        { label: '我的固废', value: (res.data.totalWastePublished || 0) + '条', icon: 'Folder', bgColor: '#e8f5e9', iconColor: '#2D8A56' },
        { label: '进行中订单', value: '--', icon: 'Document', bgColor: '#e8f5e9', iconColor: '#2D8A56' },
        { label: '已完成订单', value: '--', icon: 'CircleCheck', bgColor: '#e8f5e9', iconColor: '#2D8A56' },
        { label: '处置企业', value: (res.data.totalDisposers || 0) + '家', icon: 'OfficeBuilding', bgColor: '#e8f5e9', iconColor: '#2D8A56' }
      ]
    }
  } catch { /* use defaults */ }
  finally { loading.value = false }
})
</script>

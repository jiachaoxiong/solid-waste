<template>
  <el-card class="stat-card" shadow="hover" :body-style="{ padding: '20px' }">
    <div class="stat-inner">
      <div class="stat-icon" :style="{ background: bgColor }">
        <el-icon :size="20" :color="iconColor"><component :is="icon" /></el-icon>
      </div>
      <div class="stat-info">
        <div class="stat-value">{{ value }}</div>
        <div class="stat-label">{{ label }}</div>
      </div>
    </div>
  </el-card>
</template>

<script setup>
/**
 * 统计数字卡片 —— 用于各 Dashboard 顶部数据概览
 */
defineProps({
  label: { type: String, required: true },
  value: { type: [String, Number], required: true },
  icon: { type: [String, Object], default: 'DataAnalysis' },
  bgColor: { type: String, default: '#e8f5e9' },
  iconColor: { type: String, default: '#2D8A56' }
})
</script>

<style scoped>
.stat-card { cursor: pointer; border-radius: var(--radius-md); }
.stat-inner { display: flex; align-items: center; gap: 16px; }
.stat-icon {
  width: 48px;
  height: 48px;
  border-radius: 8px;
  display: flex;
  align-items: center;
  justify-content: center;
  flex-shrink: 0;
}
.stat-value { font-size: 24px; font-weight: bold; color: var(--text-primary); line-height: 1.2; }
.stat-label { font-size: 13px; color: var(--text-secondary); margin-top: 2px; }
</style>

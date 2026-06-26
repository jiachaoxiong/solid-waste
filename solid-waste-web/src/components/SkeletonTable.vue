<template>
  <el-card class="skeleton-table-card" :body-style="{ padding: '20px' }">
    <el-skeleton :rows="rows" animated />
  </el-card>
</template>

<script setup>
/**
 * 表格骨架屏 —— 列表页加载中占位
 */
defineProps({
  rows: { type: Number, default: 5 }
})
</script>

<style scoped>
.skeleton-table-card { border-radius: 8px; }
</style>

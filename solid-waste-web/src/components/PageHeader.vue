<template>
  <div class="page-header">
    <div class="header-left">
      <h2 class="page-title">{{ title }}</h2>
      <p v-if="description" class="page-desc">{{ description }}</p>
    </div>
    <div v-if="$slots.extra" class="header-right">
      <slot name="extra" />
    </div>
  </div>
</template>

<script setup>
/**
 * 页面标题栏 —— 所有内部页面的统一标题区域
 */
defineProps({
  title: { type: String, required: true },
  description: { type: String, default: '' }
})
</script>

<style scoped>
.page-header {
  display: flex;
  justify-content: space-between;
  align-items: flex-start;
  margin-bottom: 24px;
}
.page-title { font-size: 20px; color: var(--text-primary); font-weight: 600; }
.page-desc { color: var(--text-secondary); margin-top: 4px; font-size: 13px; }
.header-right { flex-shrink: 0; }
</style>

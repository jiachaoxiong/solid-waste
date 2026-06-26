<template>
  <el-button
    class="theme-toggle"
    :icon="isDark ? 'Sunny' : 'Moon'"
    circle
    @click="appStore.toggleTheme()"
    :title="isDark ? '切换亮色模式' : '切换暗色模式'"
  />
</template>

<script setup>
/**
 * 暗色/亮色模式切换按钮
 */
import { computed } from 'vue'
import { useAppStore } from '@/stores/useAppStore'

const appStore = useAppStore()
const isDark = computed(() => appStore.theme === 'dark')
</script>

<style scoped>
.theme-toggle {
  border: none;
  background: transparent;
  color: var(--text-secondary);
  font-size: 18px;
}
.theme-toggle:hover {
  color: var(--color-primary);
}
</style>

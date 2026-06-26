<template>
  <!-- 路由过渡动画 -->
  <router-view v-slot="{ Component, route }">
    <transition name="fade-slide" mode="out-in">
      <component :is="Component" :key="route.path" />
    </transition>
  </router-view>
</template>

<script setup>
/**
 * 京津冀典型固废综合管理系统 — 根组件
 * 职责：提供路由出口 + 过渡动画
 * 暗色模式初始化由 useAppStore 在创建时自动完成
 */
import { onMounted } from 'vue'
import { useAppStore } from './stores/useAppStore'

const appStore = useAppStore()

onMounted(() => {
  // 确保主题在挂载时已应用
  appStore.applyTheme(appStore.theme)
})
</script>

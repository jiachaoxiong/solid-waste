<template>
  <el-breadcrumb separator="/">
    <el-breadcrumb-item v-for="item in items" :key="item.path" :to="item.path">
      {{ item.title }}
    </el-breadcrumb-item>
  </el-breadcrumb>
</template>

<script setup>
/**
 * 面包屑导航 —— 位于后台 Layout 顶栏左侧
 * 通过 useAppStore.breadcrumbs 驱动
 */
import { computed } from 'vue'
import { useAppStore } from '@/stores/useAppStore'

const appStore = useAppStore()
const items = computed(() => appStore.breadcrumbs)
</script>

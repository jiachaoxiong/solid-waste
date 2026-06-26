<template>
  <div class="empty-state">
    <el-empty :description="description" :image-size="120">
      <template v-if="$slots.default" #default>
        <slot />
      </template>
    </el-empty>
  </div>
</template>

<script setup>
/**
 * 空状态组件 —— 列表/表格无数据时展示
 */
defineProps({
  description: { type: String, default: '暂无数据' }
})
</script>

<style scoped>
.empty-state {
  padding: 48px 0;
  text-align: center;
}
</style>

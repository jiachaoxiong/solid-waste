<template>
  <el-card class="skeleton-card" :body-style="{ padding: '20px' }">
    <div class="skeleton-inner">
      <el-skeleton animated>
        <template #template>
          <div style="display:flex;align-items:center;gap:16px;">
            <el-skeleton-item variant="rect" style="width:48px;height:48px;border-radius:8px;" />
            <div style="flex:1;">
              <el-skeleton-item variant="text" style="width:60%;" />
              <el-skeleton-item variant="text" style="width:30%;margin-top:4px;" />
            </div>
          </div>
        </template>
      </el-skeleton>
    </div>
  </el-card>
</template>

<script setup>
/**
 * 卡片骨架屏 —— Dashboard 加载中占位
 */
</script>

<style scoped>
.skeleton-card { border-radius: 8px; }
</style>

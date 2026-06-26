<template>
  <el-popover placement="bottom-end" :width="320" trigger="click">
    <template #reference>
      <el-badge :value="unreadCount" :hidden="unreadCount === 0" class="notification-badge">
        <el-button class="notification-btn" icon="Bell" circle />
      </el-badge>
    </template>
    <div class="notification-panel">
      <div class="notification-header flex-between">
        <span class="notification-title">消息通知</span>
        <el-button type="primary" link size="small" @click="notifStore.clearAll()">全部已读</el-button>
      </div>
      <div v-if="notifStore.notifications.length === 0" class="notification-empty">
        <el-empty description="暂无通知" :image-size="60" />
      </div>
      <div v-else class="notification-list">
        <!-- 后续接入真实数据 -->
      </div>
    </div>
  </el-popover>
</template>

<script setup>
/**
 * 通知铃铛 —— 位于后台 Layout 顶栏右侧
 * 当前为前端壳，后续接入 /api/notifications
 */
import { computed } from 'vue'
import { useNotificationStore } from '@/stores/useNotificationStore'

const notifStore = useNotificationStore()
const unreadCount = computed(() => notifStore.unreadCount)
</script>

<style scoped>
.notification-btn {
  border: none;
  background: transparent;
  color: var(--text-secondary);
  font-size: 18px;
}
.notification-btn:hover { color: var(--color-primary); }
.notification-panel { min-height: 100px; }
.notification-header { padding-bottom: 8px; border-bottom: 1px solid var(--border-color); }
.notification-title { font-weight: 600; font-size: 14px; }
.notification-empty { padding: 24px 0; }
</style>

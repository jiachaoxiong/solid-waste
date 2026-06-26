/**
 * 通知状态管理 —— 前端壳，后续接入后端 API
 */
import { defineStore } from 'pinia'
import { ref, computed } from 'vue'

export const useNotificationStore = defineStore('notification', () => {
  const notifications = ref([])

  const unreadCount = computed(() =>
    notifications.value.filter(n => !n.read).length
  )

  // TODO: 后续接入 /api/notifications 接口
  function fetchNotifications() {
    // 前端壳：模拟数据（暂时空数组）
    notifications.value = []
  }

  function markRead(id) {
    const n = notifications.value.find(item => item.id === id)
    if (n) n.read = true
  }

  function clearAll() {
    notifications.value = []
  }

  return { notifications, unreadCount, fetchNotifications, markRead, clearAll }
})

/**
 * AI 客服状态管理 —— 从 AiChatWidget.vue 抽离，便于复用
 */
import { defineStore } from 'pinia'
import { ref } from 'vue'
import { aiChat } from '@/api/ai'
import { useAuthStore } from '@/stores/useAuthStore'

export const useChatStore = defineStore('chat', () => {
  const messages = ref([])
  const sessionId = ref(generateUUID())
  const isOpen = ref(false)
  const loading = ref(false)

  function generateUUID() {
    return 'xxxxxxxx-xxxx-4xxx-yxxx-xxxxxxxxxxxx'.replace(/[xy]/g, c => {
      const r = Math.random() * 16 | 0
      return (c === 'x' ? r : (r & 0x3 | 0x8)).toString(16)
    })
  }

  function togglePanel() {
    isOpen.value = !isOpen.value
  }

  function newSession() {
    sessionId.value = generateUUID()
    messages.value = []
  }

  async function sendMessage(text) {
    if (!text.trim() || loading.value) return
    messages.value.push({ role: 'user', content: text })
    loading.value = true
    try {
      const authStore = useAuthStore()
      const res = await aiChat({ question: text, sessionId: sessionId.value }, authStore.userInfo?.userId || 0)
      messages.value.push({
        role: 'assistant',
        content: res.data?.answer || '抱歉，我没有理解你的问题。',
        sources: res.data?.sources || []
      })
    } catch {
      messages.value.push({
        role: 'assistant',
        content: '抱歉，AI 服务暂时不可用，请稍后再试。',
        sources: []
      })
    } finally {
      loading.value = false
    }
  }

  return { messages, sessionId, isOpen, loading, togglePanel, newSession, sendMessage }
})

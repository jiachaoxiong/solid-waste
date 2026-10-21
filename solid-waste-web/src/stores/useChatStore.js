/**
 * AI 客服状态管理 —— 从 AiChatWidget.vue 抽离，便于复用
 * <p>
 * <b>⚠️ 当前全项目没有任何组件引用本 store</b>（AI 客服实际由
 * {@code views/components/AiChatWidget.vue} 自行维护状态）。保留它是为了将来复用，
 * 但请注意它是<b>第二份实现</b>：改动 AI 客服的对话数据结构（如消息字段名、
 * 引用来源的判空语义）时必须同步 AiChatWidget.vue，否则一旦启用就会出现两套行为。
 * <p>
 * <b>⚠️ 它还停留在非流式时代</b>：这里调的是 {@code aiChat}（一次性返回整段回答），
 * 而 {@code AiChatWidget.vue} 已经改成 {@code streamChat}（边生成边显示、可中途停止）。
 * 直接启用本 store 会丢掉"停止生成"的能力。要用它，先把 sendMessage 改成流式，
 * 否则用户会得到一个"看起来能用、但停不下来"的客服窗口。
 */
import { defineStore } from 'pinia'
import { ref } from 'vue'
import { aiChat, clearChatMemory } from '@/api/ai'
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

  async function newSession() {
    sessionId.value = generateUUID()
    messages.value = []
    // 与 AiChatWidget.vue 保持一致：登录用户的记忆由服务端按 userId 保存，
    // 只清前端气泡并不等于"AI 忘了"，必须同时请求后端清空
    const authStore = useAuthStore()
    if (authStore.userInfo?.userId) {
      try {
        await clearChatMemory()
      } catch {
        messages.value.push({
          role: 'assistant',
          content: '已开启新会话，但服务端记忆清理失败，AI 可能仍记得上一轮内容。',
          sources: []
        })
      }
    }
  }

  async function sendMessage(text) {
    if (!text.trim() || loading.value) return
    messages.value.push({ role: 'user', content: text })
    loading.value = true
    try {
      const res = await aiChat({ question: text, sessionId: sessionId.value })
      messages.value.push({
        role: 'assistant',
        content: res.data?.answer || '抱歉，我没有理解你的问题。',
        sources: res.data?.sources || [],
        // 与 AiChatWidget.vue 一致：只有真正走完 AI 调用的消息才标记为"已回答"，
        // 用于区分"未命中知识库"与"本地兜底文案"
        answered: true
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

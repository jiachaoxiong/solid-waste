<template>
  <div class="ai-chat-widget">
    <!-- 悬浮按钮 -->
    <div class="ai-fab" @click="togglePanel" :class="{ active: isOpen }">
      <el-icon :size="24"><ChatDotRound v-if="!isOpen" /><Close v-else /></el-icon>
      <span v-if="!isOpen" class="fab-label">AI客服</span>
    </div>

    <!-- 对话面板 -->
    <transition name="slide-up">
      <div v-if="isOpen" class="ai-panel">
        <div class="ai-panel-header">
          <span>🤖 AI 固废管理助手</span>
          <el-button type="primary" link @click="newSession">
            <el-icon><Refresh /></el-icon>
          </el-button>
        </div>

        <div class="ai-messages" ref="msgContainer">
          <!-- 欢迎语 -->
          <div class="ai-msg assistant">
            <div class="ai-msg-content">
              你好！我是固废管理AI助手，可以帮你解答：<br/>
              • 固废分类标准与编码<br/>
              • 处理方式与资源化利用<br/>
              • 京津冀相关政策法规<br/>
              • 平台使用帮助<br/>
              请问有什么需要帮助的？
            </div>
          </div>

          <!-- 对话记录 -->
          <!--
            ★ 必须用 {{ }} 插值而不是 v-html：msg.content 是 LLM 生成的文本，
            而模型输出受知识库文档内容影响（管理员上传的文档、甚至提问本身都可能诱导
            模型复述出 HTML）。v-html 会把这段文本当 HTML 执行 —— 本组件是**全站悬浮、
            匿名可用**的入口，等于给了一个持久化的存储型 XSS 通道：
            上传一篇含 <img src=x onerror=...> 的文档即可在任意访客浏览器里执行脚本。
            换行由 CSS 的 white-space: pre-wrap 负责，因此这里不需要 <br/> 也不需要转义函数。
          -->
          <div v-for="(msg, idx) in messages" :key="idx" class="ai-msg" :class="msg.role">
            <div class="ai-msg-content">{{ msg.content }}</div>
            <!-- 引用来源 -->
            <div v-if="msg.sources && msg.sources.length > 0" class="ai-sources">
              <div class="source-title">📚 参考来源：</div>
              <div v-for="(s, si) in msg.sources" :key="si" class="source-item">
                <el-icon><Link /></el-icon>
                <span>{{ s.filename }}</span>
              </div>
            </div>
            <!--
              未命中知识库时的显式提示：以前"没有引用来源"和"有引用来源但恰好都为空"
              在界面上完全一样，用户会把无依据的回答误当成有依据的。
            -->
            <div v-else-if="msg.role === 'assistant' && msg.answered" class="ai-sources ai-sources-empty">
              <div class="source-title">未命中知识库</div>
              <div class="source-item">以下内容基于模型的通用知识，未经平台知识库佐证</div>
            </div>
          </div>

          <!-- 加载状态 -->
          <div v-if="loading" class="ai-msg assistant">
            <div class="ai-msg-content typing">AI正在思考中<span class="dots">...</span></div>
          </div>
        </div>

        <div class="ai-input-area">
          <el-input
            v-model="inputText"
            placeholder="请输入你的问题..."
            @keyup.enter="sendMessage"
            :disabled="loading"
          >
            <template #append>
              <el-button type="primary" @click="sendMessage" :disabled="loading || !inputText.trim()">
                <el-icon><Promotion /></el-icon>
              </el-button>
            </template>
          </el-input>
        </div>
      </div>
    </transition>
  </div>
</template>

<script setup>
import { ref, nextTick } from 'vue'
import { aiChat, clearChatMemory } from '../../api/ai'
import { useAuthStore } from '@/stores/useAuthStore'

const authStore = useAuthStore()

const isOpen = ref(false)
const loading = ref(false)
const inputText = ref('')
const messages = ref([])
const sessionId = ref(generateUUID())
const msgContainer = ref(null)

/** 生成 UUID v4 格式的会话ID */
function generateUUID() {
  return 'xxxxxxxx-xxxx-4xxx-yxxx-xxxxxxxxxxxx'.replace(/[xy]/g, c => {
    const r = Math.random() * 16 | 0
    return (c === 'x' ? r : (r & 0x3 | 0x8)).toString(16)
  })
}

/** 切换面板展开/收起 */
function togglePanel() {
  isOpen.value = !isOpen.value
}

/**
 * 新建会话
 * <p>
 * 登录用户的对话记忆保存在服务端（按 userId 隔离，见 ChatServiceImpl#memoryConversationId），
 * 因此只清空本地气泡并不等于"AI 忘了" —— 必须同时请求后端清空。
 * 清理失败时如实提示：让用户以为已经忘了、实际还记着，比报错更糟。
 */
async function newSession() {
  sessionId.value = generateUUID()
  messages.value = []
  if (authStore.userInfo?.userId) {
    try {
      await clearChatMemory()
    } catch (e) {
      messages.value.push({
        role: 'assistant',
        content: '已开启新会话，但服务端记忆清理失败，AI 可能仍记得上一轮内容。',
        sources: []
      })
    }
  }
}

/** 发送消息 */
async function sendMessage() {
  const text = inputText.value.trim()
  if (!text || loading.value) return

  messages.value.push({ role: 'user', content: text })
  inputText.value = ''
  loading.value = true

  try {
    const res = await aiChat({
      question: text,
      sessionId: sessionId.value
    })

    messages.value.push({
      role: 'assistant',
      content: res.data?.answer || '抱歉，我没有理解你的问题，请换个方式再问一次。',
      sources: res.data?.sources || [],
      // 只有"真正走完一次 AI 调用"的消息才允许展示"未命中知识库"提示，
      // 否则本地兜底文案（如网络异常）也会被标成"基于通用知识"，属于误导
      answered: true
    })
  } catch (e) {
    // 优先展示后端给的中文业务提示（如"本月 AI 用量已达上限…"、模型未配置）。
    // 判据刻意用"含不含中文"而不是错误码/正则白名单：后台对用户可见的提示都是中文，
    // 而 axios 的技术文案（"Request failed with status code 500"、"Network Error"、
    // 测试里的 "network down"）都是英文 —— 把英文技术信息糊到用户脸上还不如给一句人话兜底。
    const raw = e?.response?.data?.message || e?.message
    const isUserFacing = typeof raw === 'string' && /[\u4e00-\u9fa5]/.test(raw)
    messages.value.push({
      role: 'assistant',
      content: isUserFacing ? raw : '抱歉，AI 服务暂时不可用，请稍后再试。',
      sources: []
    })
  } finally {
    loading.value = false
    await nextTick()
    scrollToBottom()
  }
}

/** 滚动消息列表到底部 */
function scrollToBottom() {
  if (msgContainer.value) {
    msgContainer.value.scrollTop = msgContainer.value.scrollHeight
  }
}
</script>

<style scoped>
.ai-chat-widget {
  position: fixed;
  bottom: 24px;
  right: 24px;
  z-index: 9999;
}
.ai-fab {
  width: 56px;
  height: 56px;
  border-radius: 50%;
  background: linear-gradient(135deg, #0d4a2d 0%, #2d8a56 100%);
  display: flex;
  align-items: center;
  justify-content: center;
  cursor: pointer;
  box-shadow: 0 4px 16px rgba(45, 138, 86, 0.4);
  transition: all 0.3s;
  color: #fff;
}
.ai-fab:hover {
  transform: scale(1.1);
}
.ai-fab.active {
  background: #909399;
}
.fab-label {
  font-size: 10px;
  position: absolute;
  bottom: -18px;
  white-space: nowrap;
  color: #606266;
}
.ai-panel {
  position: absolute;
  bottom: 68px;
  right: 0;
  width: 380px;
  height: 520px;
  background: #fff;
  border-radius: 12px;
  box-shadow: 0 8px 32px rgba(0, 0, 0, 0.12);
  display: flex;
  flex-direction: column;
  overflow: hidden;
}
.ai-panel-header {
  display: flex;
  justify-content: space-between;
  align-items: center;
  padding: 12px 16px;
  background: linear-gradient(135deg, #0d4a2d 0%, #2d8a56 100%);
  color: #fff;
  font-size: 14px;
  font-weight: 600;
}
.ai-messages {
  flex: 1;
  overflow-y: auto;
  padding: 16px;
  background: #f5f7fa;
}
.ai-msg {
  margin-bottom: 12px;
  display: flex;
  flex-direction: column;
}
.ai-msg.user {
  align-items: flex-end;
}
.ai-msg.assistant {
  align-items: flex-start;
}
.ai-msg-content {
  max-width: 85%;
  padding: 10px 14px;
  border-radius: 12px;
  font-size: 13px;
  line-height: 1.6;
  /* 换行由 CSS 负责，替代原先"把 \n 替换成 <br/> 再交给 v-html"的做法（那会引入 XSS）：
     pre-wrap 既保留换行与空格，又不会把文本当 HTML 解析 */
  white-space: pre-wrap;
  word-break: break-word;
}
.ai-msg.user .ai-msg-content {
  background: #2D8A56;
  color: #fff;
  border-bottom-right-radius: 4px;
}
.ai-msg.assistant .ai-msg-content {
  background: #fff;
  color: #303133;
  border-bottom-left-radius: 4px;
  box-shadow: 0 1px 4px rgba(0,0,0,0.06);
}
.typing .dots::after {
  content: '';
  animation: typing 1.5s infinite;
}
@keyframes typing {
  0% { content: '.'; }
  33% { content: '..'; }
  66% { content: '...'; }
}
.ai-sources {
  margin-top: 6px;
  padding: 8px 12px;
  background: #e8f5e9;
  border-radius: 8px;
  font-size: 12px;
  max-width: 85%;
}
.source-title {
  color: #2D8A56;
  font-weight: 600;
  margin-bottom: 4px;
}
/* 未命中知识库的提示：浅灰+虚线边，视觉上明确区别于"有引用来源"的绿色块 */
.ai-sources-empty {
  background: #f4f4f5;
  border: 1px dashed #dcdfe6;
}
.ai-sources-empty .source-title {
  color: #909399;
}
.source-item {
  color: #909399;
  display: flex;
  align-items: center;
  gap: 4px;
  margin-top: 2px;
}
.ai-input-area {
  padding: 12px;
  border-top: 1px solid #ebeef5;
  background: #fff;
}
.slide-up-enter-active, .slide-up-leave-active {
  transition: all 0.3s ease;
}
.slide-up-enter-from, .slide-up-leave-to {
  opacity: 0;
  transform: translateY(20px);
}
</style>

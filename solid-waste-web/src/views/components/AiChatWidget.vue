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
            <div class="ai-msg-content" :class="{ typing: msg.streaming && !msg.content }">
              <template v-if="msg.content">{{ msg.content }}</template>
              <!-- 流已经开始但一个字都还没到：这是"思考中"，不是空回答 -->
              <template v-else-if="msg.streaming">AI正在思考中<span class="dots">...</span></template>
              <!-- 用户在第一片文字到达之前就点了停止：必须说明为什么这里是空的 -->
              <template v-else-if="msg.stopped">（已停止生成）</template>
            </div>
            <!--
              中止标记：半截回答与完整回答在视觉上必须能区分开，
              否则用户会把"说到一半就停"的内容当成完整结论。
            -->
            <div v-if="msg.stopped && msg.content" class="ai-stopped">已停止生成</div>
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
        </div>

        <div class="ai-input-area">
          <!--
            输入框在生成期间**不禁用**：用户想"重新输一遍正确的问题"时，
            应当可以边等边把正确的文字敲进去，按下「停止」后立刻回车重发。
            生成期间按回车不会重复发送（sendMessage 里有 loading 守卫）。
          -->
          <el-input
            v-model="inputText"
            placeholder="请输入你的问题..."
            @keyup.enter="sendMessage"
          >
            <template #append>
              <!--
                生成中把「发送」换成「停止」：这是本次改造的核心入口。
                点它会 abort 掉 fetch，服务端随即取消到模型的上游请求 —— 真正停止生成。
              -->
              <el-button
                v-if="loading"
                type="danger"
                data-test="stop-btn"
                @click="stopGenerating"
              >停止</el-button>
              <el-button
                v-else
                type="primary"
                data-test="send-btn"
                @click="sendMessage"
                :disabled="!inputText.trim()"
              >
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
import { ref, nextTick, onUnmounted } from 'vue'
import { streamChat, clearChatMemory } from '../../api/ai'
import { useAuthStore } from '@/stores/useAuthStore'

const authStore = useAuthStore()

const isOpen = ref(false)
const loading = ref(false)
const inputText = ref('')
const messages = ref([])
const sessionId = ref(generateUUID())
const msgContainer = ref(null)

/**
 * 当前这次流式请求的中止句柄
 *
 * 存在的唯一目的是「停止」按钮：`abort()` 会让浏览器关闭连接，
 * 服务端写帧失败后取消上游订阅，模型因此真的停止生成（而不是只在界面上不显示）。
 * 同一时刻最多一条流（见 sendMessage 的 loading 守卫），所以只需要一个句柄。
 */
const abortController = ref(null)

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
 * 停止生成
 * <p>
 * 只负责发信号 —— 界面上的"生成中"状态由 sendMessage 的 finally 统一收尾。
 * 不在这里直接把 loading 置 false 的原因：abort 之后 fetch 的 read() 会立刻 reject，
 * 由那条路径统一处理"已经收到的部分怎么展示"，避免两处各写一套。
 */
function stopGenerating() {
  abortController.value?.abort()
}

/**
 * 新建会话
 * <p>
 * 登录用户的对话记忆保存在服务端（按 userId 隔离，见 ChatServiceImpl#memoryConversationId），
 * 因此只清空本地气泡并不等于"AI 忘了" —— 必须同时请求后端清空。
 * 清理失败时如实提示：让用户以为已经忘了、实际还记着，比报错更糟。
 */
async function newSession() {
  // 先停掉正在生成的回答：否则那条已经被界面丢弃的流会继续在服务端烧 token
  stopGenerating()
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

/** 发送消息（流式接收，可被「停止」中断） */
async function sendMessage() {
  const text = inputText.value.trim()
  // loading 期间忽略重复发送：两段回答同时写进不同气泡时，「停止」只能停掉其中一条，
  // 另一条会继续在服务端烧 token 直到自己结束
  if (!text || loading.value) return

  messages.value.push({ role: 'user', content: text })
  inputText.value = ''
  // 先放一个空气泡占位：第一片文字到达之前它显示"AI正在思考中"，
  // 到达之后就变成正常的流式输出 —— 用户不必盯着一个与回答无关的转圈
  messages.value.push({
    role: 'assistant',
    content: '',
    sources: [],
    answered: false,
    streaming: true,
    stopped: false
  })
  // 取数组里那份响应式代理：之后的增量必须落在它身上才会触发视图更新
  const reply = messages.value[messages.value.length - 1]

  loading.value = true
  const controller = new AbortController()
  abortController.value = controller

  try {
    await streamChat(
      { question: text, sessionId: sessionId.value },
      {
        signal: controller.signal,
        onDelta: delta => {
          reply.content += delta
          // 每来一片就贴底：流式输出时用户视线在最后一行，不跟随会"看着文字往上跑"
          scrollToBottom()
        },
        onDone: event => {
          reply.sources = event.sources || []
          // 只有"真正走完一次 AI 调用"的消息才允许展示"未命中知识库"提示，
          // 否则本地兜底文案（如网络异常）也会被标成"基于通用知识"，属于误导
          reply.answered = true
        }
      }
    )
  } catch (e) {
    if (e?.name === 'AbortError') {
      // 用户主动停止：保留已生成的部分，并打上 stopped 标记（模板里显示"已停止生成"）
      reply.stopped = true
    } else {
      // 优先展示后端给的中文业务提示（如"本月 AI 用量已达上限…"、模型未配置）。
      // 判据刻意用"含不含中文"而不是错误码/正则白名单：后台对用户可见的提示都是中文，
      // 而技术文案（"Request failed with status code 500"、"Network Error"、
      // 测试里的 "network down"）都是英文 —— 把英文技术信息糊到用户脸上还不如给一句人话兜底。
      const raw = e?.message
      const isUserFacing = typeof raw === 'string' && /[\u4e00-\u9fa5]/.test(raw)
      const tip = isUserFacing ? raw : '抱歉，AI 服务暂时不可用，请稍后再试。'
      // 已经收到一部分内容时不要整段替换：用户看到过的文字凭空消失，比在末尾附一句错误更困惑
      reply.content = reply.content ? `${reply.content}\n\n（${tip}）` : tip
    }
  } finally {
    reply.streaming = false
    loading.value = false
    abortController.value = null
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

// 组件销毁（路由切换、父级卸载）时不能留下一条还在烧钱的流
onUnmounted(() => {
  stopGenerating()
})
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
}@keyframes typing {
  0% { content: '.'; }
  33% { content: '..'; }
  66% { content: '...'; }
}
/* 中止标记 —— 用橙色而不是灰色：灰色容易被忽略，而"这只是一半"必须被看见 */
.ai-stopped {
  margin-top: 4px;
  font-size: 12px;
  color: #e6a23c;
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

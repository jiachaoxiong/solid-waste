/**
 * AI 模块 API —— 智能客服对话、知识库管理、文档上传
 */
import request from '../utils/request'
import { createSseParser } from '../utils/sse'

/**
 * AI 智能客服对话（**非流式**，一次性返回整段回答）
 * 不传任何身份参数：后端只认 Authorization 头里的 JWT（见 AiController#currentUserIdOrAnonymous），
 * 请求体/查询串里的 userId 一律不生效 —— 因此这里刻意不再带 userId（曾经带过，是无效参数）
 *
 * ⚠️ 悬浮客服（AiChatWidget）已改用 {@link streamChat}：本接口必须等模型把整段回答生成完
 * 才能返回，用户在中途既发不出新问题、也停不下这次生成。保留它是因为它仍是最简单的调用方式
 * （curl / 自动化脚本 / 单元测试），并不是前端主路径。
 */
export function aiChat(data) {
  return request.post('/public/ai/chat', data)
}

/**
 * AI 智能客服对话（**流式**，边生成边回调，可中途停止）—— 前端主路径
 *
 * ## 为什么用 fetch 而不是 axios
 * axios 的浏览器适配器基于 XHR，拿不到"边收边处理"的响应流（`onDownloadProgress` 只给
 * 已缓冲的整体进度，且拿不到可增量解码的字节流）。要逐字上屏、并且在用户点「停止」时
 * 立刻掐断连接，只能用 `fetch` + `ReadableStream` + `AbortController`。
 *
 * ## 停止是怎么生效的
 * `signal.abort()` 会让浏览器关闭连接 → 服务端写帧失败 → 取消订阅 → 向上取消到模型服务的
 * HTTP 连接，**模型真的停止生成**（见 AiController#chatStream）。
 * 因此中止之后 `onDone` 不会、也不应该被调用：调用方必须自己处理 `AbortError`。
 *
 * ## 错误仍遵守项目约定
 * 限流（429）、配额超限（HTTP 200 + 业务码）都发生在服务端开启 SSE **之前**，
 * 所以它们返回的是普通 JSON（`Result`）。本函数靠"响应头是不是 event-stream"来区分，
 * 并把 `message` 包成 `Error` 抛出 —— 与 axios 拦截器的行为保持一致，
 * 调用方（AiChatWidget）因此可以复用同一套"中文提示优先"的展示逻辑。
 *
 * @param {{question: string, sessionId?: string, kbId?: number}} data 请求体
 * @param {object} handlers 回调集合
 * @param {AbortSignal} [handlers.signal] 中止信号；用户点「停止」时由组件 abort
 * @param {(text: string) => void} [handlers.onDelta] 收到一段新增文本时回调（已按到达顺序）
 * @param {(event: {sources?: Array, sessionId?: string}) => void} [handlers.onDone] 正常结束时回调，
 *        携带引用来源；**被中止时不会调用**
 * @returns {Promise<void>} 流结束（或异常）时 resolve/reject
 * @throws {Error} 业务失败（message 为后端中文提示）、网络失败、或中止（`name === 'AbortError'`）
 */
export async function streamChat(data, { signal, onDelta, onDone } = {}) {
  const token = localStorage.getItem('token')
  const headers = {
    'Content-Type': 'application/json',
    // Accept 不是为了服务端协商（它固定返回 event-stream），而是让代理/网关日志里能看出这是一条流
    Accept: 'text/event-stream'
  }
  if (token) {
    headers.Authorization = `Bearer ${token}`
  }

  const response = await fetch('/api/public/ai/chat/stream', {
    method: 'POST',
    headers,
    body: JSON.stringify(data),
    signal
  })

  // 业务失败/限流会以普通 JSON 返回（此时服务端还没开始发流），必须先把它的中文提示读出来
  const contentType = response.headers.get('content-type') || ''
  if (!contentType.includes('text/event-stream')) {
    const body = await response.json().catch(() => null)
    throw new Error(body?.message || '网络异常，请稍后再试')
  }
  // 走到这里说明服务端已进入流式模式；HTTP 状态此时必然是 200
  if (!response.body) {
    throw new Error('当前浏览器不支持流式响应，请升级浏览器或换用 Chrome/Edge')
  }

  const parser = createSseParser(event => {
    if (event?.type === 'delta') {
      // 空片段没有意义：不回调就不会触发一次无用的响应式更新
      if (event.text) onDelta?.(event.text)
      return
    }
    if (event?.type === 'done') {
      onDone?.(event)
      return
    }
    // 未知类型一律忽略：服务端将来新增帧类型时，老前端不能因此报错
  })

  const reader = response.body.getReader()
  const decoder = new TextDecoder('utf-8')
  try {
    // eslint-disable-next-line no-constant-condition
    while (true) {
      const { done, value } = await reader.read()
      if (done) break
      // stream: true —— 一个多字节汉字可能被拆在两个 chunk 里，不能在这里就解码出替换字符
      parser.push(decoder.decode(value, { stream: true }))
    }
  } finally {
    // 正常读完时 releaseLock 让连接彻底释放；被 abort 时 read() 会抛
    // AbortError，这里的 releaseLock 同样必要，否则 reader 会一直占着流
    reader.releaseLock()
  }
}


/**
 * 清空当前登录用户的对话记忆（需登录）
 * 只清"多轮上下文"，不删除已落库的问答记录；匿名用户没有记忆，调用无意义
 */
export function clearChatMemory() {
  return request.delete('/ai/chat/memory')
}

/** 获取知识库列表 */
export function getKnowledgeBaseList(workspaceId = 0) {
  return request.get('/admin/knowledge-base/list', { params: { workspaceId } })
}

/** 创建知识库 */
export function createKnowledgeBase(data) {
  return request.post('/admin/knowledge-base', data)
}

/** 删除知识库 */
export function deleteKnowledgeBase(kbId) {
  return request.delete(`/admin/knowledge-base/${kbId}`)
}

/** 上传文档 */
export function uploadDocument(kbId, file) {
  const formData = new FormData()
  formData.append('file', file)
  return request.post(`/admin/knowledge-base/${kbId}/document`, formData, {
    headers: { 'Content-Type': 'multipart/form-data' },
    // 上传是同步处理：Tika 解析 + 多次 Embedding + 1 次回读验证，
    // 全局 15s 超时对稍大的文档不够用（超时后前端报错，但服务端其实还在跑并已产生费用）
    timeout: 120000
  })
}

/**
 * 重建知识库下全部文档的向量
 * 用于修复"文档显示已完成、但检索不到内容"（向量库重启丢数据/索引未生效）
 */
export function rebuildVectors(kbId) {
  // 耗时与文档量成正比，必须单独放宽超时，不能用全局的 15s
  return request.post(`/admin/knowledge-base/${kbId}/rebuild-vectors`, null, {
    timeout: 300000
  })
}

/** 获取文档列表 */
export function getDocumentList(kbId) {
  return request.get(`/admin/knowledge-base/${kbId}/document`)
}

/** 删除文档 */
export function deleteDocument(docId) {
  return request.delete(`/admin/knowledge-base/document/${docId}`)
}

/**
 * 查询某个月的企业 AI 用量（管理员接口，只读）
 * 按企业统计、不按账号：同一家企业下的多个员工会合并成一行 —— 这正是"多开账号绕不过配额"的体现
 * @param {string} [month] 统计月份 'yyyy-MM'；不传时由后端取当前月
 *   （后端口径是 Asia/Shanghai，不是浏览器时区；响应里的 data.month 才是真正生效的月份）
 */
export function getAiUsage(month) {
  return request.get('/admin/ai-usage', { params: month ? { month } : {} })
}

/**
 * 把一名员工的历史 AI 记忆转交给同企业的另一名员工（企业管理员操作）
 *
 * 为什么是"转交"而不是"共享"：记忆里会出现报价、产能、客户名等敏感内容，
 * 默认按人私有；员工离职时唯一正确的做法是把记忆**移交**给接手人，
 * 而不是让全企业都能翻看别人的对话。
 *
 * 返回的 `data.movedMessages` 是本次搬走的条数；**0 也是成功**
 * （交出方本来就没有记忆），前端不要把它当成失败去提示。
 *
 * @param {{fromUserId: number, toUserId: number}} data
 *   两个ID都必须来自**当前企业成员列表**：它们在服务端会被重新校验是否同企业，
 *   前端只能选择、不能凭空构造。
 */
export function handoverMemory(data) {
  return request.post('/ai/memory/handover', data)
}

/**
 * SSE（Server-Sent Events）帧解析器 —— 把浏览器 ReadableStream 的字节片段还原成一条条消息
 *
 * ## 为什么不用 `EventSource`
 * `EventSource` 只支持 GET、不能带请求体、也不能自定义 `Authorization` 头。而 AI 对话
 * 必须用 POST 传问题与会话ID，且登录用户要靠 JWT 才能命中服务端记忆。
 * 因此这里用 `fetch` + `ReadableStream` 手工解析 —— 代价就是本文件存在的理由。
 *
 * ## 为什么不能"来一段就 JSON.parse 一段"
 * TCP/HTTP 不保证一次 `read()` 的边界与一条 SSE 消息的边界对齐：
 *  - 一条消息可能被拆成两个 chunk（后半截是非法 JSON，直接 parse 会抛错）；
 *  - 多个消息也可能挤在同一个 chunk 里（只 parse 一次会丢消息）。
 * 因此必须维护缓冲区，**只在遇到空行（`\n\n`）时才切出一帧**。
 *
 * ## 容错策略
 * 单帧解析失败只丢弃这一帧，绝不向上抛异常：一条脏数据不该让整条回答中断 ——
 * 用户看到的将是"少了一小段文字"，而不是"回答到一半突然报错"。
 */

/**
 * 创建一个有状态的 SSE 解析器
 *
 * @param {(payload: any) => void} onEvent 每解析出一条完整消息时回调，参数是 `data` 的 JSON 解析结果
 *        <p>
 *        回调抛出的异常会被吞掉（见容错策略），因此调用方不必自己 try/catch。
 * @returns {{ push: (chunk: string) => void }} 解析器：把每个文本片段交给 `push`
 */
export function createSseParser(onEvent) {
  // 缓冲区保存"还没等到空行"的残留内容；跨 chunk 累积，因此必须定义在闭包里
  let buffer = ''

  return {
    push(chunk) {
      if (!chunk) return
      // 统一换行：SSE 规范允许 CRLF，而 indexOf('\n\n') 只认 LF。
      // 不归一化的话，Windows 风格的 CRLF 消息会一直堆在缓冲区里永远切不出来。
      buffer += chunk.replace(/\r\n/g, '\n')

      let boundary
      while ((boundary = buffer.indexOf('\n\n')) >= 0) {
        const frame = buffer.slice(0, boundary)
        buffer = buffer.slice(boundary + 2)
        const payload = extractData(frame)
        if (payload === null) continue
        try {
          onEvent(JSON.parse(payload))
        } catch {
          // 半帧 / 非 JSON / 心跳帧：丢弃即可，不中断整条流
        }
      }
    }
  }
}

/**
 * 从一帧原始文本里取出 `data` 字段的内容
 *
 * 规范要点：
 *  - 一帧可以有多个 `data:` 行，按规范要用 `\n` 连接；
 *  - `data:` 之后的一个空格是**可选**的分隔符（Spring 的 SseEmitter 就不加空格），
 *    因此要同时兼容 `data:{"a":1}` 与 `data: {"a":1}`；
 *  - 以 `:` 开头的是注释行（服务端常用于心跳保活），应当忽略。
 *
 * @param {string} frame 一帧的原始文本（不含结尾空行）
 * @returns {string|null} data 内容；该帧不含 data（如纯注释/心跳）时返回 null
 */
function extractData(frame) {
  const lines = frame.split('\n')
  const dataLines = []
  for (const line of lines) {
    if (!line.startsWith('data:')) continue
    // 只去掉紧跟冒号的那一个空格，其余空格属于数据本身（JSON 里空格是合法的）
    dataLines.push(line.slice(5).replace(/^ /, ''))
  }
  if (dataLines.length === 0) return null
  return dataLines.join('\n')
}

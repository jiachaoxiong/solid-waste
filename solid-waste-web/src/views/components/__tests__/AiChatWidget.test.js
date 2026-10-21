/**
 * AiChatWidget 组件测试 —— 守住四件曾经出错/容易退化的行为
 *
 * ① **模型输出必须按纯文本渲染（XSS 回归）**
 *    原实现是 `<div class="ai-msg-content" v-html="formatMsg(msg.content)">`，
 *    而 formatMsg 只把 `\n` 换成 `<br/>`，**没有任何转义**。
 *    msg.content 是 LLM 生成的文本，而模型输出受知识库文档内容影响：
 *    管理员上传一篇含 `<img src=x onerror=...>` 的文档，模型复述出来就会在
 *    任意访客浏览器里执行脚本 —— 而本组件是**全站悬浮、匿名可用**的入口。
 *    反事实：把模板改回 v-html 后，下面的 `find('img')` 断言立即失败。
 *
 * ② **"未命中知识库"必须显式提示，且不能把本地兜底文案也算进去**
 *    引用来源为空时，用户会把"模型的通用知识"误当成"有依据的回答"。
 *    但网络异常时的兜底提示（"AI 服务暂时不可用"）不属于此类，不能被标成
 *    "基于通用知识"——所以只有真正走完一次 AI 调用的消息才带 answered 标记。
 *
 * ③ **"新建会话"必须同时清服务端记忆（登录用户）**
 *    登录用户的记忆按 userId 存在服务端（见 ChatServiceImpl#memoryConversationId），
 *    只清空界面气泡并不等于"AI 忘了"。
 *
 * ④ **回答必须能被打断（本次新增）**
 *    改用流式后，"输错了内容"的用户点「停止」应当：立刻拿回控制权、
 *    已生成的部分保留且被明确标注为"已停止生成"、并且能马上重新提问。
 *    反事实：删掉 stopGenerating() 里的 abort()，停止用例会立刻失败
 *    （请求不会中止、loading 一直为 true、停止按钮永远不消失）。
 */
import { describe, it, expect, vi, beforeEach } from 'vitest'
import { mount, flushPromises } from '@vue/test-utils'
import { createPinia, setActivePinia } from 'pinia'
import ElementPlus from 'element-plus'

vi.mock('@/api/ai', () => ({
  streamChat: vi.fn(),
  clearChatMemory: vi.fn()
}))

import { streamChat, clearChatMemory } from '@/api/ai'
import { useAuthStore } from '@/stores/useAuthStore'
import AiChatWidget from '@/views/components/AiChatWidget.vue'

/** Element Plus 图标在真实应用里由 main.js 全局注册，测试中 stub 掉即可 */
const GLOBAL_STUBS = {
  'el-icon': true,
  ChatDotRound: true,
  Close: true,
  Refresh: true,
  Link: true,
  Promotion: true
}

/**
 * 打开面板后的组件实例
 *
 * @param {import('pinia').Pinia} [pinia] 需要预置登录状态时传入同一个 pinia 实例，
 *        否则组件里的 useAuthStore() 与测试里的不是同一份状态
 */
async function mountWidget(pinia = createPinia()) {
  setActivePinia(pinia)
  const wrapper = mount(AiChatWidget, {
    global: {
      plugins: [pinia, ElementPlus],
      stubs: GLOBAL_STUBS
    }
  })
  await wrapper.find('.ai-fab').trigger('click')
  return wrapper
}

/** 输入问题并回车发送，等待异步回答落地 */
async function ask(wrapper, question = '固废怎么分类？') {
  const input = wrapper.find('.ai-input-area input')
  await input.setValue(question)
  await input.trigger('keyup.enter')
  await flushPromises()
}

/** 取最后一条助手回复（第一条是固定欢迎语，它在 v-for 之外） */
function lastReply(wrapper) {
  const replies = wrapper.findAll('.ai-msg.assistant')
  return replies[replies.length - 1]
}

/**
 * 让 streamChat 模拟一次"完整"的流式回答
 *
 * 刻意把整段回答切成两片下发：即便用例的意图是验证展示结果，
 * 它同时也在验证"多片增量会被正确拼接到同一个气泡里"。
 */
function mockAnswerOnce(answer, sources = []) {
  streamChat.mockImplementation(async (data, { onDelta, onDone } = {}) => {
    const cut = Math.ceil(answer.length / 2)
    onDelta(answer.slice(0, cut))
    onDelta(answer.slice(cut))
    onDone({ type: 'done', sessionId: data.sessionId, sources })
  })
}

/**
 * 让 streamChat 挂起并在 abort 时以 AbortError 结束 —— 模拟"生成到一半被用户停止"
 *
 * @param {string} partial 中止前已经下发的文字
 * @param {() => void} onAbort 中止时回调，供用例断言"确实发出了中止信号"
 */
function mockAbortableStream(partial, onAbort) {
  streamChat.mockImplementation((data, { signal, onDelta } = {}) => new Promise((resolve, reject) => {
    if (partial) onDelta(partial)
    signal?.addEventListener('abort', () => {
      onAbort?.()
      const error = new Error('aborted')
      error.name = 'AbortError'
      reject(error)
    })
  }))
}

beforeEach(() => {
  vi.clearAllMocks()
  // useAuthStore 初始化时会从 localStorage 读 userInfo，若不清理，上一个用例
  // 通过 setUserInfo() 写入的登录态会"泄漏"到下一个用例（匿名用例会因此误判为已登录）
  localStorage.clear()
})

describe('AiChatWidget 渲染安全', () => {
  it('模型回答里的 HTML 不得被解析成 DOM 节点（XSS 回归）', async () => {
    const xssPayload = '<img src=x onerror="window.__dshXss=1">固废分为四大类'
    mockAnswerOnce(xssPayload)

    const wrapper = await mountWidget()
    await ask(wrapper)

    // 关键断言：注入的 img 标签没有变成真实节点
    expect(wrapper.find('.ai-msg-content img').exists()).toBe(false)
    // 内容也不能被"为了安全"整段丢弃，用户仍应看到原始文本
    expect(lastReply(wrapper).text()).toContain('<img src=x onerror="window.__dshXss=1">')
    expect(window.__dshXss).toBeUndefined()
  })

  it('换行按原样保留（不需要 <br/> 也不需要 v-html）', async () => {
    mockAnswerOnce('第一行\n第二行')

    const wrapper = await mountWidget()
    await ask(wrapper)

    expect(lastReply(wrapper).text()).toContain('第一行\n第二行')
  })
})

describe('AiChatWidget 引用来源与无依据提示', () => {
  it('命中知识库时展示引用来源文件名', async () => {
    mockAnswerOnce('依据知识库回答', [{ filename: 'kb_doc.txt', similarity: 0.9 }])

    const wrapper = await mountWidget()
    await ask(wrapper)

    const sources = lastReply(wrapper).find('.ai-sources')
    expect(sources.exists()).toBe(true)
    expect(sources.text()).toContain('kb_doc.txt')
    // 命中时不应出现"未命中知识库"的提示块
    expect(lastReply(wrapper).find('.ai-sources-empty').exists()).toBe(false)
  })

  it('未命中知识库时明确告知回答没有知识库佐证', async () => {
    mockAnswerOnce('通用知识回答', [])

    const wrapper = await mountWidget()
    await ask(wrapper)

    const empty = lastReply(wrapper).find('.ai-sources-empty')
    expect(empty.exists()).toBe(true)
    expect(empty.text()).toContain('未命中知识库')
  })

  it('本地兜底文案（接口失败）不得被标成"基于通用知识"', async () => {
    streamChat.mockRejectedValue(new Error('network down'))

    const wrapper = await mountWidget()
    await ask(wrapper)

    const reply = lastReply(wrapper)
    expect(reply.text()).toContain('AI 服务暂时不可用')
    // 这不是模型基于通用知识的回答，而是本地兜底，不能给用户"知识库没命中"的暗示
    expect(reply.find('.ai-sources-empty').exists()).toBe(false)
  })
})

describe('AiChatWidget 错误提示', () => {
  it('后端给的中文业务提示要原样展示（例如企业 AI 额度用尽）', async () => {
    // 额度用尽的响应体是 HTTP 200 + 业务码 429，streamChat 会抛 Error(后端 message)
    streamChat.mockRejectedValue(
      new Error('本月 AI 用量已达上限（1000/1000 token），请下月再试或联系管理员提高额度')
    )

    const wrapper = await mountWidget()
    await ask(wrapper)

    const reply = lastReply(wrapper)
    expect(reply.text()).toContain('用量已达上限')
    // 配额提示的价值就在于"说清楚为什么"，不能被万能兜底文案吞掉
    expect(reply.text()).not.toContain('AI 服务暂时不可用')
  })

  it('技术错误信息不得直接糊到用户脸上', async () => {
    streamChat.mockRejectedValue(new Error('Request failed with status code 500'))

    const wrapper = await mountWidget()
    await ask(wrapper)

    const reply = lastReply(wrapper)
    expect(reply.text()).toContain('AI 服务暂时不可用')
    expect(reply.text()).not.toContain('status code')
  })
})

describe('AiChatWidget 流式输出与打断', () => {
  it('回答边生成边上屏，不必等全部结束', async () => {
    let handlers
    streamChat.mockImplementation((data, h) => {
      handlers = h
      return new Promise(() => {})
    })

    const wrapper = await mountWidget()
    await ask(wrapper)

    handlers.onDelta('第一段')
    await flushPromises()
    expect(lastReply(wrapper).text()).toContain('第一段')
    // 第二段还没来，此时不应该已经出现在界面上（证明不是"攒完再渲染"）
    expect(lastReply(wrapper).text()).not.toContain('第二段')

    handlers.onDelta('第二段')
    await flushPromises()
    expect(lastReply(wrapper).text()).toContain('第一段第二段')
  })

  it('生成期间输入框仍可用，便于立刻改写问题', async () => {
    mockAbortableStream('')

    const wrapper = await mountWidget()
    await ask(wrapper)

    // 关键：如果输入框被禁用，用户就没法在等待时把正确的问题先敲好
    expect(wrapper.find('.ai-input-area input').attributes('disabled')).toBeUndefined()
    expect(wrapper.find('[data-test="stop-btn"]').exists()).toBe(true)
  })

  it('点「停止」中止请求，保留已生成内容并标注"已停止生成"', async () => {
    let aborted = false
    mockAbortableStream('说到一半的内容', () => { aborted = true })

    const wrapper = await mountWidget()
    await ask(wrapper)
    expect(wrapper.find('[data-test="stop-btn"]').exists()).toBe(true)

    await wrapper.find('[data-test="stop-btn"]').trigger('click')
    await flushPromises()

    // 1) 真的发出了中止信号（服务端据此取消上游模型调用）
    expect(aborted).toBe(true)
    // 2) 已经生成的部分要保留 —— 用户看过的文字不能凭空消失
    expect(lastReply(wrapper).text()).toContain('说到一半的内容')
    // 3) 必须明确标注是半截，否则会被当成完整回答
    expect(lastReply(wrapper).text()).toContain('已停止生成')
    // 4) 界面回到可发送状态
    expect(wrapper.find('[data-test="stop-btn"]').exists()).toBe(false)
  })

  it('停止后可以立刻重新提问（这才是"输错了"的完整闭环）', async () => {
    let aborted = false
    mockAbortableStream('错误的回答', () => { aborted = true })

    const wrapper = await mountWidget()
    await ask(wrapper, '输错的问题')
    await wrapper.find('[data-test="stop-btn"]').trigger('click')
    await flushPromises()
    expect(aborted).toBe(true)

    // 第二次请求正常完成
    mockAnswerOnce('正确的回答', [])
    await ask(wrapper, '正确的问题')

    expect(streamChat).toHaveBeenCalledTimes(2)
    expect(lastReply(wrapper).text()).toContain('正确的回答')
    // 半截的那条仍留在历史里，且仍然带着停止标记
    const replies = wrapper.findAll('.ai-msg.assistant')
    expect(replies[1].text()).toContain('已停止生成')
  })

  it('一个字都没输出就被停止时，气泡要说明原因而不是留空', async () => {
    mockAbortableStream('')

    const wrapper = await mountWidget()
    await ask(wrapper)
    await wrapper.find('[data-test="stop-btn"]').trigger('click')
    await flushPromises()

    expect(lastReply(wrapper).text()).toContain('已停止生成')
  })
})

describe('AiChatWidget 新建会话与服务端记忆', () => {
  /** 点面板头部的「新建会话」按钮 */
  async function clickNewSession(wrapper) {
    await wrapper.find('.ai-panel-header .el-button').trigger('click')
    await flushPromises()
  }

  it('登录用户点「新建会话」时必须请求后端清空记忆', async () => {
    clearChatMemory.mockResolvedValue({ data: true })
    const pinia = createPinia()
    setActivePinia(pinia)
    useAuthStore().setUserInfo({ userId: 9, username: 'producer' })

    const wrapper = await mountWidget(pinia)
    await clickNewSession(wrapper)

    // 只清界面气泡不等于"AI 忘了"：服务端那份记忆必须一并清掉
    expect(clearChatMemory).toHaveBeenCalledTimes(1)
  })

  it('匿名访客点「新建会话」不发清理请求', async () => {
    const wrapper = await mountWidget()

    // 先守住本用例的前提：确实是未登录状态（否则"没发请求"会因为错误的原因通过）
    expect(useAuthStore().isLoggedIn).toBe(false)

    await clickNewSession(wrapper)

    // 匿名访客本来就没有记忆；发这个请求既无意义，也会白白触发一次 401
    expect(clearChatMemory).not.toHaveBeenCalled()
  })

  it('清理失败时必须如实告知，不能假装已经忘记', async () => {
    clearChatMemory.mockRejectedValue(new Error('backend down'))
    const pinia = createPinia()
    setActivePinia(pinia)
    useAuthStore().setUserInfo({ userId: 9, username: 'producer' })

    const wrapper = await mountWidget(pinia)
    await clickNewSession(wrapper)

    expect(wrapper.text()).toContain('服务端记忆清理失败')
  })

  it('生成中点「新建会话」会先中止当前请求（否则被丢弃的流会继续烧 token）', async () => {
    let aborted = false
    mockAbortableStream('还没说完', () => { aborted = true })

    const wrapper = await mountWidget()
    await ask(wrapper)
    await clickNewSession(wrapper)

    expect(aborted).toBe(true)
    // 气泡已被清空，界面上不应还挂着一条"生成中"的回答
    expect(wrapper.findAll('.ai-msg.assistant')).toHaveLength(1)
  })
})

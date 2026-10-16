/**
 * AiChatWidget 组件测试 —— 守住两件曾经出错的事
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
 *    只清空界面气泡并不等于"AI 忘了"。反事实：把 newSession 里的 clearChatMemory()
 *    去掉，下面的用例立即失败；而匿名访客本就没有记忆，不该发这个请求。
 */
import { describe, it, expect, vi, beforeEach } from 'vitest'
import { mount, flushPromises } from '@vue/test-utils'
import { createPinia, setActivePinia } from 'pinia'
import ElementPlus from 'element-plus'

vi.mock('@/api/ai', () => ({
  aiChat: vi.fn(),
  clearChatMemory: vi.fn()
}))

import { aiChat, clearChatMemory } from '@/api/ai'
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

beforeEach(() => {
  vi.clearAllMocks()
  // useAuthStore 初始化时会从 localStorage 读 userInfo，若不清理，上一个用例
  // 通过 setUserInfo() 写入的登录态会"泄漏"到下一个用例（匿名用例会因此误判为已登录）
  localStorage.clear()
})

describe('AiChatWidget 渲染安全', () => {
  it('模型回答里的 HTML 不得被解析成 DOM 节点（XSS 回归）', async () => {
    const xssPayload = '<img src=x onerror="window.__dshXss=1">固废分为四大类'
    aiChat.mockResolvedValue({ data: { answer: xssPayload, sources: [] } })

    const wrapper = await mountWidget()
    await ask(wrapper)

    // 关键断言：注入的 img 标签没有变成真实节点
    expect(wrapper.find('.ai-msg-content img').exists()).toBe(false)
    // 内容也不能被"为了安全"整段丢弃，用户仍应看到原始文本
    expect(lastReply(wrapper).text()).toContain('<img src=x onerror="window.__dshXss=1">')
    expect(window.__dshXss).toBeUndefined()
  })

  it('换行按原样保留（不需要 <br/> 也不需要 v-html）', async () => {
    aiChat.mockResolvedValue({ data: { answer: '第一行\n第二行', sources: [] } })

    const wrapper = await mountWidget()
    await ask(wrapper)

    expect(lastReply(wrapper).text()).toContain('第一行\n第二行')
  })
})

describe('AiChatWidget 引用来源与无依据提示', () => {
  it('命中知识库时展示引用来源文件名', async () => {
    aiChat.mockResolvedValue({
      data: { answer: '依据知识库回答', sources: [{ filename: 'kb_doc.txt', similarity: 0.9 }] }
    })

    const wrapper = await mountWidget()
    await ask(wrapper)

    const sources = lastReply(wrapper).find('.ai-sources')
    expect(sources.exists()).toBe(true)
    expect(sources.text()).toContain('kb_doc.txt')
    // 命中时不应出现"未命中知识库"的提示块
    expect(lastReply(wrapper).find('.ai-sources-empty').exists()).toBe(false)
  })

  it('未命中知识库时明确告知回答没有知识库佐证', async () => {
    aiChat.mockResolvedValue({ data: { answer: '通用知识回答', sources: [] } })

    const wrapper = await mountWidget()
    await ask(wrapper)

    const empty = lastReply(wrapper).find('.ai-sources-empty')
    expect(empty.exists()).toBe(true)
    expect(empty.text()).toContain('未命中知识库')
  })

  it('本地兜底文案（接口失败）不得被标成"基于通用知识"', async () => {
    aiChat.mockRejectedValue(new Error('network down'))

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
    // 额度用尽的响应体是 HTTP 200 + 业务码 429，request.js 会 reject(new Error(后端 message))
    aiChat.mockRejectedValue(
      new Error('本月 AI 用量已达上限（1000/1000 token），请下月再试或联系管理员提高额度')
    )

    const wrapper = await mountWidget()
    await ask(wrapper)

    const reply = lastReply(wrapper)
    expect(reply.text()).toContain('用量已达上限')
    // 配额提示的价值就在于"说清楚为什么"，不能被万能兜底文案吞掉
    expect(reply.text()).not.toContain('AI 服务暂时不可用')
  })

  it('axios 的英文技术信息不得直接糊到用户脸上', async () => {
    aiChat.mockRejectedValue(new Error('Request failed with status code 500'))

    const wrapper = await mountWidget()
    await ask(wrapper)

    const reply = lastReply(wrapper)
    expect(reply.text()).toContain('AI 服务暂时不可用')
    expect(reply.text()).not.toContain('status code')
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
})

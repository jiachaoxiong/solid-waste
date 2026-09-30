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
 */
import { describe, it, expect, vi, beforeEach } from 'vitest'
import { mount, flushPromises } from '@vue/test-utils'
import { createPinia } from 'pinia'
import ElementPlus from 'element-plus'

vi.mock('@/api/ai', () => ({
  aiChat: vi.fn()
}))

import { aiChat } from '@/api/ai'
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

/** 打开面板后的组件实例 */
async function mountWidget() {
  const wrapper = mount(AiChatWidget, {
    global: {
      plugins: [createPinia(), ElementPlus],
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

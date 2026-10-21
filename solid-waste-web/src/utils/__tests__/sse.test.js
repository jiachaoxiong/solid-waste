/**
 * SSE 解析器单元测试
 *
 * 这是流式对话里最容易出错的一环，而它的失败方式都很隐蔽：
 * 少解析一条消息 → 回答"缺一段"；多解析/解析错 → 回答错乱。
 * 因此这里逐个覆盖真实网络下必然出现的情形（拆包、粘包、CRLF、无空格的 data:）。
 */
import { describe, it, expect, vi } from 'vitest'
import { createSseParser } from '@/utils/sse'

/** 建一个收集所有事件的解析器 */
function collect() {
  const events = []
  const parser = createSseParser(event => events.push(event))
  return { events, parser }
}

describe('createSseParser', () => {
  it('一条完整消息解析成一次回调', () => {
    const { events, parser } = collect()
    parser.push('data: {"type":"delta","text":"你好"}\n\n')

    expect(events).toEqual([{ type: 'delta', text: '你好' }])
  })

  it('被拆成两个 chunk 的一条消息，只在补齐空行后才回调一次', () => {
    const { events, parser } = collect()

    // 前半截：此时还不知道消息是否完整，绝不能提前 JSON.parse（会抛错）
    parser.push('data: {"type":"delta","te')
    expect(events).toHaveLength(0)

    // 后半截补上，并带上分隔空行
    parser.push('xt":"你好"}\n\n')
    expect(events).toEqual([{ type: 'delta', text: '你好' }])
  })

  it('一个 chunk 里挤了两条消息时，两条都要解析出来', () => {
    const { events, parser } = collect()
    parser.push('data: {"type":"delta","text":"A"}\n\ndata: {"type":"delta","text":"B"}\n\n')

    expect(events.map(e => e.text)).toEqual(['A', 'B'])
  })

  it('兼容 data: 后没有空格的写法（Spring 的 SseEmitter 就是这种）', () => {
    const { events, parser } = collect()
    parser.push('data:{"type":"done"}\n\n')

    expect(events).toEqual([{ type: 'done' }])
  })

  it('CRLF 换行同样能切出消息', () => {
    const { events, parser } = collect()
    parser.push('data: {"type":"done"}\r\n\r\n')

    expect(events).toEqual([{ type: 'done' }])
  })

  it('心跳/注释帧与非 JSON 帧被丢弃，不抛异常也不中断后续消息', () => {
    const { events, parser } = collect()

    // 纯注释行（服务端保活用）：没有 data 行，直接跳过
    parser.push(': keep-alive\n\n')
    expect(events).toHaveLength(0)

    // 半帧垃圾数据：丢弃，但不能让后面的正常消息一起丢掉
    parser.push('data: not-json\n\n')
    expect(events).toHaveLength(0)

    parser.push('data: {"type":"delta","text":"还活着"}\n\n')
    expect(events).toEqual([{ type: 'delta', text: '还活着' }])
  })

  it('多行 data 按规范用换行拼接', () => {
    const { events, parser } = collect()
    parser.push('data: {"type":"delta",\ndata: "text":"拼接"}\n\n')

    expect(events).toEqual([{ type: 'delta', text: '拼接' }])
  })

  it('空 chunk 与空字符串不会误触发回调', () => {
    const { events, parser } = collect()
    const onEvent = vi.fn()

    parser.push('')
    parser.push(undefined)

    expect(events).toHaveLength(0)
    expect(onEvent).not.toHaveBeenCalled()
  })
})

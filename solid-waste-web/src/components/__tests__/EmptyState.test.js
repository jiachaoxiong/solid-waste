/**
 * EmptyState 组件单元测试
 *
 * 测试范围：
 * - 默认描述文字渲染
 * - 自定义描述文字
 * - 默认插槽内容渲染
 *
 * 说明：EmptyState 内部使用 Element Plus 的 el-empty，但组件测试应聚焦于
 * 「EmptyState 自身的职责」——容器、description 透传、插槽转发 ——
 * 而不是 Element Plus 的渲染细节，因此这里对 el-empty 做 stub。
 *
 * 注意：不做 stub 直接 mount 会得到空文本。原因是 el-empty 未在测试中注册，
 * 未注册的组件不会被解析渲染，其内部内容与插槽都不会出现在 wrapper.text() 中。
 * 生产环境不受影响，main.js 已通过 app.use(ElementPlus) 全局注册。
 */
import { describe, it, expect } from 'vitest'
import { mount } from '@vue/test-utils'
import EmptyState from '@/components/EmptyState.vue'

/** el-empty 的最小替身：渲染 description，并保留默认插槽 */
const ElEmptyStub = {
  name: 'ElEmpty',
  props: { description: String, imageSize: Number },
  template:
    '<div class="el-empty">' +
    '<span class="el-empty__description">{{ description }}</span>' +
    '<slot />' +
    '</div>'
}

/** 统一的挂载入口：注入 el-empty stub */
const mountEmptyState = (options = {}) =>
  mount(EmptyState, {
    global: { stubs: { 'el-empty': ElEmptyStub } },
    ...options
  })

describe('EmptyState 空状态组件', () => {
  describe('基础渲染', () => {
    it('应当渲染默认描述文字"暂无数据"', () => {
      const wrapper = mountEmptyState()

      expect(wrapper.text()).toContain('暂无数据')
    })

    it('应当渲染自定义描述文字', () => {
      const wrapper = mountEmptyState({
        props: {
          description: '暂无固废信息'
        }
      })

      expect(wrapper.text()).toContain('暂无固废信息')
    })

    it('应当渲染空状态容器', () => {
      const wrapper = mountEmptyState()

      expect(wrapper.find('.empty-state').exists()).toBe(true)
    })
  })

  describe('插槽内容', () => {
    it('无插槽内容时应当正常渲染', () => {
      const wrapper = mountEmptyState()
      expect(wrapper.find('.empty-state').exists()).toBe(true)
    })

    it('有默认插槽内容时应当在 empty-state 内部渲染', () => {
      const wrapper = mountEmptyState({
        slots: {
          default: '<button>添加数据</button>'
        }
      })

      expect(wrapper.text()).toContain('添加数据')
    })
  })

  describe('属性类型', () => {
    it('description 属性的默认值为"暂无数据"', () => {
      const wrapper = mountEmptyState()
      expect(wrapper.props('description')).toBe('暂无数据')
    })

    it('description 属性应当接受 String 类型', () => {
      const wrapper = mountEmptyState({
        props: { description: '自定义描述' }
      })
      expect(wrapper.props('description')).toBe('自定义描述')
    })
  })
})

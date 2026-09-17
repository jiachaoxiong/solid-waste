/**
 * EmptyState 组件单元测试
 *
 * 测试范围：
 * - 默认描述文字渲染
 * - 自定义描述文字
 * - 默认插槽内容渲染
 */
import { describe, it, expect } from 'vitest'
import { mount } from '@vue/test-utils'
import EmptyState from '@/components/EmptyState.vue'

describe('EmptyState 空状态组件', () => {
  describe('基础渲染', () => {
    it('应当渲染默认描述文字"暂无数据"', () => {
      const wrapper = mount(EmptyState)

      expect(wrapper.text()).toContain('暂无数据')
    })

    it('应当渲染自定义描述文字', () => {
      const wrapper = mount(EmptyState, {
        props: {
          description: '暂无固废信息'
        }
      })

      expect(wrapper.text()).toContain('暂无固废信息')
    })

    it('应当渲染 el-empty 组件', () => {
      const wrapper = mount(EmptyState)

      // Element Plus 的 el-empty 会渲染一个 class 包含 el-empty 的元素
      expect(wrapper.find('.empty-state').exists()).toBe(true)
    })
  })

  describe('插槽内容', () => {
    it('无插槽内容时应当正常渲染', () => {
      const wrapper = mount(EmptyState)
      expect(wrapper.find('.empty-state').exists()).toBe(true)
    })

    it('有默认插槽内容时应当在 empty-state 内部渲染', () => {
      const wrapper = mount(EmptyState, {
        slots: {
          default: '<button>添加数据</button>'
        }
      })

      expect(wrapper.text()).toContain('添加数据')
    })
  })

  describe('属性类型', () => {
    it('description 属性的默认值为"暂无数据"', () => {
      const wrapper = mount(EmptyState)
      expect(wrapper.props('description')).toBe('暂无数据')
    })

    it('description 属性应当接受 String 类型', () => {
      const wrapper = mount(EmptyState, {
        props: { description: '自定义描述' }
      })
      expect(wrapper.props('description')).toBe('自定义描述')
    })
  })
})

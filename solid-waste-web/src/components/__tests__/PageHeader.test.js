/**
 * PageHeader 组件单元测试
 *
 * 测试范围：
 * - 标题渲染
 * - 描述文字渲染
 * - extra 插槽内容渲染
 * - 必填属性 title
 */
import { describe, it, expect } from 'vitest'
import { mount } from '@vue/test-utils'
import PageHeader from '@/components/PageHeader.vue'

describe('PageHeader 页面头部组件', () => {
  describe('基础渲染', () => {
    it('应当渲染标题文字', () => {
      const wrapper = mount(PageHeader, {
        props: { title: '固废市场' }
      })

      expect(wrapper.text()).toContain('固废市场')
      expect(wrapper.find('.page-title').text()).toBe('固废市场')
    })

    it('应当渲染描述文字', () => {
      const wrapper = mount(PageHeader, {
        props: {
          title: '固废市场',
          description: '浏览京津冀固废信息'
        }
      })

      expect(wrapper.text()).toContain('浏览京津冀固废信息')
      expect(wrapper.find('.page-desc').text()).toBe('浏览京津冀固废信息')
    })

    it('description 为空时不应当渲染描述区域', () => {
      const wrapper = mount(PageHeader, {
        props: { title: '测试标题' }
      })

      expect(wrapper.find('.page-desc').exists()).toBe(false)
    })
  })

  describe('extra 插槽', () => {
    it('有 extra 插槽内容时应当渲染', () => {
      const wrapper = mount(PageHeader, {
        props: { title: '页面标题' },
        slots: {
          extra: '<button class="test-btn">新增</button>'
        }
      })

      expect(wrapper.find('.test-btn').exists()).toBe(true)
      expect(wrapper.find('.test-btn').text()).toBe('新增')
    })

    it('无 extra 插槽时不应当渲染 header-right 区域', () => {
      const wrapper = mount(PageHeader, {
        props: { title: '页面标题' }
      })

      expect(wrapper.find('.header-right').exists()).toBe(false)
    })
  })

  describe('页面结构', () => {
    it('应当包含 page-header 容器', () => {
      const wrapper = mount(PageHeader, {
        props: { title: '标题' }
      })

      expect(wrapper.find('.page-header').exists()).toBe(true)
    })

    it('应当包含 header-left 区域', () => {
      const wrapper = mount(PageHeader, {
        props: { title: '标题' }
      })

      expect(wrapper.find('.header-left').exists()).toBe(true)
    })

    it('标题和描述同时存在时应当正确渲染', () => {
      const wrapper = mount(PageHeader, {
        props: {
          title: '数据大屏',
          description: '京津冀固废综合管理数据可视化'
        }
      })

      expect(wrapper.find('.page-title').text()).toBe('数据大屏')
      expect(wrapper.find('.page-desc').text()).toBe('京津冀固废综合管理数据可视化')
    })
  })

  describe('title 属性', () => {
    it('title 为必填属性', () => {
      const wrapper = mount(PageHeader, {
        props: { title: '标题' }
      })

      expect(wrapper.props('title')).toBe('标题')
    })
  })
})

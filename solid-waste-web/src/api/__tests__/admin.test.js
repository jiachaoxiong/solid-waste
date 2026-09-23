/**
 * admin API 单元测试 —— 重点守护企业审核接口的「类型 + ID」定位契约
 *
 * 背景（真实缺陷，2026-09-23 修复）：
 * 产生企业与处置企业分属两张表、主键各自自增，合并列表里会出现 id 相同、
 * 仅 type 不同的两条记录（实测种子数据 6/6 全部冲突）。
 * 前端曾经只把 row.id 传给审核接口，导致对处置企业点「通过」时，
 * 后端把同 id 的产生企业置为已通过。
 *
 * 因此这里断言的不是"函数被调用了"，而是**请求 URL 里必须同时出现 type 与 id** ——
 * 这正是当初被悄悄丢掉的那一环。
 */
import { describe, it, expect, vi, beforeEach } from 'vitest'

/** 用假的 request 替换真实的 axios 实例，避免测试发起真实请求 */
vi.mock('@/utils/request', () => ({
  default: {
    get: vi.fn(() => Promise.resolve({ data: {} })),
    put: vi.fn(() => Promise.resolve({ data: {} })),
    post: vi.fn(() => Promise.resolve({ data: {} })),
    delete: vi.fn(() => Promise.resolve({ data: {} }))
  }
}))

import request from '@/utils/request'
import { getEnterpriseAuditList, approveEnterprise, rejectEnterprise } from '@/api/admin'

describe('admin API - 企业审核', () => {
  beforeEach(() => {
    vi.clearAllMocks()
  })

  describe('approveEnterprise 审核通过', () => {
    it('应当把 type 与 id 都拼进 URL（防止只传 id 而审错企业）', async () => {
      await approveEnterprise('DISPOSER', 3)

      expect(request.put).toHaveBeenCalledTimes(1)
      expect(request.put).toHaveBeenCalledWith('/admin/enterprise/DISPOSER/3/approve')
    })

    it('产生企业同样带上 PRODUCER 类型', async () => {
      await approveEnterprise('PRODUCER', 7)

      expect(request.put).toHaveBeenCalledWith('/admin/enterprise/PRODUCER/7/approve')
    })
  })

  describe('rejectEnterprise 审核驳回', () => {
    it('应当把 type 与 id 都拼进 URL，并把 reason 作为查询参数', async () => {
      await rejectEnterprise('DISPOSER', 3, '资质不符合要求')

      expect(request.put).toHaveBeenCalledTimes(1)
      expect(request.put).toHaveBeenCalledWith(
        '/admin/enterprise/DISPOSER/3/reject',
        null,
        { params: { reason: '资质不符合要求' } }
      )
    })
  })

  describe('getEnterpriseAuditList 审核列表', () => {
    it('应当把筛选与分页参数透传为 params', async () => {
      await getEnterpriseAuditList({ auditStatus: 0, page: 1, size: 10 })

      expect(request.get).toHaveBeenCalledWith('/admin/enterprise/list', {
        params: { auditStatus: 0, page: 1, size: 10 }
      })
    })
  })
})

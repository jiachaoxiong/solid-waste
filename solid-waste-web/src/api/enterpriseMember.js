/**
 * 企业成员 API 模块 —— 一家企业下的多个员工账号（B 端）
 *
 * 为什么单独一个文件而不是塞进 producer.js / disposer.js：
 *   成员管理对**产生企业与处置企业完全相同**（同一套接口、同一套语义），
 *   复制到两个文件里会出现"改了一边忘了另一边"的经典漂移；
 *   而放进 ai.js 也不对 —— 成员不是 AI 能力。
 *   后端也只有一组角色无关的接口（`/api/enterprise/members`，需要 PRODUCER 或 DISPOSER 身份），
 *   所以前端按"一个后端资源一个文件"的既有组织方式（auth/admin/ai/producer/disposer）新增本文件。
 *
 * 三个接口都**不接受企业ID参数**：企业归属完全由后端从 JWT 推导。
 * 客户端若传得进企业ID，就等于开放了"把别人拉进任意企业"的入口。
 */
import request from '../utils/request'

/**
 * 查询本企业成员列表
 *
 * 返回的数组里可能有一行 `owner=true` 的**合成行**（企业归属账号）：
 * 它在成员表里没有记录，id 为 null，前端必须把它当作不可停用的成员展示 ——
 * 否则企业管理员会看到"成员列表里没有我自己"。
 */
export function getEnterpriseMembers() {
  return request.get('/enterprise/members')
}

/**
 * 添加企业成员
 *
 * @param {{username: string, memberRole: 'ADMIN'|'STAFF'}} data
 *   只传用户名 + 角色：目标企业由后端从 JWT 推导，前端无法指定。
 *   传 userId 反而会把"选人"变成"抄主键"，且给人一个直接指定数字的入口。
 */
export function addEnterpriseMember(data) {
  return request.post('/enterprise/members', data)
}

/**
 * 停用企业成员
 *
 * 语义是**停用**而不是物理删除：保留成员记录（审计与"这个人曾在本企业"的事实），
 * 只是不再允许其凭此身份使用企业能力；企业归属账号不可停用（后端会拒绝）。
 *
 * @param {number} userId 成员的用户ID（不是成员行ID —— 后端按用户维度定位，避免行ID被猜）
 */
export function disableEnterpriseMember(userId) {
  return request.delete(`/enterprise/members/${userId}`)
}

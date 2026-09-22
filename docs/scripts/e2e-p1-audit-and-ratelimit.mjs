/**
 * P1-3 审计留痕 + P1-14 匿名 AI 限流 端到端验证脚本
 *
 * 覆盖：
 *   P1-3  写入操作是否自动记录 created_by / updated_by（需配合 SQL 核对）
 *   P1-14 匿名调用 AI 接口是否会被按 IP 限流（返回 429）
 *
 * 运行：node docs/scripts/e2e-p1-audit-and-ratelimit.mjs
 * 前置：应用已在 http://localhost:8080 启动（dev profile），MySQL 与 Redis 可用
 */

const BASE = process.env.BASE_URL || 'http://localhost:8080';
const STAMP = Date.now();

async function req(method, path, body, token) {
  const headers = {};
  if (body) headers['Content-Type'] = 'application/json';
  if (token) headers['Authorization'] = `Bearer ${token}`;
  const res = await fetch(BASE + path, {
    method,
    headers,
    body: body ? JSON.stringify(body) : undefined
  });
  const text = await res.text();
  let json = null;
  try { json = JSON.parse(text); } catch { /* 非 JSON 响应 */ }
  return { status: res.status, json };
}

const results = [];
function check(name, cond, detail) {
  results.push({ name, pass: !!cond });
  console.log(`${cond ? 'PASS' : 'FAIL'}  ${name}${detail ? '  →  ' + detail : ''}`);
}

(async () => {
  const username = `p1_audit_${STAMP}`;
  const pass = 'Test@123456';

  console.log('===== P1-3 审计留痕 =====\n');

  const reg = await req('POST', '/api/auth/register', {
    username, password: pass, phone: '13600136000',
    role: 'PRODUCER', enterpriseName: `P1审计验证企业${STAMP}`
  });
  check('注册测试用户', reg.json?.code === 200, `HTTP=${reg.status} msg=${reg.json?.message}`);
  const token = reg.json?.data?.token;
  const userId = reg.json?.data?.userId;

  // 完善企业信息 —— 发布固废的前置条件（未完善时发布接口会被拒绝）
  const ent = await req('PUT', '/api/producer/enterprise/info', {
    enterpriseName: `P1审计验证企业${STAMP}`,
    contactPerson: '审计测试员',
    contactPhone: '13600136000',
    address: '北京市朝阳区审计验证路1号',
    city: '北京市'
  }, token);
  check('完善企业信息', ent.json?.code === 200, `HTTP=${ent.status} msg=${ent.json?.message}`);

  const wasteName = `审计验证固废${STAMP}`;
  const pub = await req('POST', '/api/producer/waste/publish', {
    categoryId: 1,
    wasteName,
    quantity: 1.5,
    storageAddress: '北京市朝阳区审计验证路1号'
  }, token);
  check('发布固废', pub.json?.code === 200, `HTTP=${pub.status} msg=${pub.json?.message}`);

  // 发布接口返回 Result<Void>（不含 id），需从列表接口按名称回查
  const list = await req('GET', '/api/producer/waste/list?page=1&size=10', null, token);
  const wasteId = (list.json?.data?.records ?? []).find(r => r.wasteName === wasteName)?.id;
  check('从列表回查固废ID', wasteId != null, `wasteId=${wasteId}`);

  const upd = await req('PUT', `/api/producer/waste/${wasteId}`, {
    categoryId: 1,
    wasteName,
    quantity: 2.5,
    storageAddress: '北京市朝阳区审计验证路2号'
  }, token);
  check('更新固废', upd.json?.code === 200, `HTTP=${upd.status} msg=${upd.json?.message}`);

  console.log(`\n待用 SQL 核对的标识：`);
  console.log(`  username = ${username}`);
  console.log(`  userId   = ${userId}`);
  console.log(`  wasteId  = ${wasteId}`);

  console.log('\n===== P1-14 匿名 AI 接口限流（阈值 20 次/分钟）=====\n');

  let limitedAt = -1;
  for (let i = 1; i <= 26; i++) {
    const r = await req('POST', '/api/public/ai/chat', { question: 'ping', sessionId: `s-${i}` }, null);
    if (r.status === 429) {
      limitedAt = i;
      break;
    }
  }
  check('匿名连续调用最终触发限流', limitedAt > 0,
    limitedAt > 0 ? `第 ${limitedAt} 次返回 429` : '26 次内未触发限流');
  check('首次 429 出现在阈值之后（>20）', limitedAt > 20, `首次 429 = 第 ${limitedAt} 次`);

  console.log('\n--- 汇总 ---');
  const passed = results.filter(r => r.pass).length;
  console.log(`${passed}/${results.length} 通过（HTTP 层）`);
  process.exit(passed === results.length ? 0 : 1);
})().catch(e => {
  console.error('脚本执行异常:', e);
  process.exit(2);
});

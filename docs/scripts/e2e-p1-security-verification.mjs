/**
 * P1 安全组端到端验证脚本
 *
 * 覆盖：
 *   P1-2  登录限流迁移到 Redis 后是否真正生效（连续失败触发锁定）
 *   P1-1  角色授权是否按预期拒绝跨角色访问（@PreAuthorize + URL 规则）
 *
 * 运行：node docs/scripts/e2e-p1-security-verification.mjs
 * 前置：应用已在 http://localhost:8080 启动，MySQL 与 Redis 可用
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
  return { status: res.status, json, text };
}

const results = [];
function check(name, cond, detail) {
  results.push({ name, pass: !!cond });
  console.log(`${cond ? 'PASS' : 'FAIL'}  ${name}${detail ? '  →  ' + detail : ''}`);
}

(async () => {
  const user = `p1_rl_${STAMP}`;
  const ctrlUser = `p1_ctrl_${STAMP}`;
  const pass = 'Test@123456';

  console.log('===== P1-2 登录限流（Redis 实现）=====\n');

  const reg = await req('POST', '/api/auth/register', {
    username: user, password: pass, phone: '13800138000',
    role: 'PRODUCER', enterpriseName: `P1限流验证企业${STAMP}`
  });
  check('注册测试用户', reg.status === 200 && reg.json?.code === 200,
    `HTTP=${reg.status} msg=${reg.json?.message}`);
  const token = reg.json?.data?.token;

  // 连续 5 次错误密码
  const failMsgs = [];
  for (let i = 1; i <= 5; i++) {
    const r = await req('POST', '/api/auth/login', { username: user, password: 'WrongPass999' });
    failMsgs.push(r.json?.message);
  }
  check('前 5 次错误登录均提示「用户名或密码错误」',
    failMsgs.length === 5 && failMsgs.every(m => m && m.includes('用户名或密码错误')),
    failMsgs[0]);

  // 第 6 次改用正确密码，应仍被限流拦截
  const locked = await req('POST', '/api/auth/login', { username: user, password: pass });
  check('第 6 次使用【正确】密码仍被限流拦截',
    locked.json?.message?.includes('登录尝试过于频繁'),
    `HTTP=${locked.status} msg=${locked.json?.message}`);

  // 对照用户：从未失败，应能正常登录（确认限流是 per-username 而非全局）
  await req('POST', '/api/auth/register', {
    username: ctrlUser, password: pass, phone: '13900139000',
    role: 'DISPOSER', enterpriseName: `P1对照企业${STAMP}`
  });
  const ctrlLogin = await req('POST', '/api/auth/login', { username: ctrlUser, password: pass });
  check('对照用户可正常登录（限流未误伤其他账号）',
    ctrlLogin.json?.code === 200 && !!ctrlLogin.json?.data?.token,
    `msg=${ctrlLogin.json?.message}`);

  console.log('\n===== P1-1 角色授权 =====\n');

  const own = await req('GET', '/api/producer/enterprise/info', null, token);
  check('PRODUCER 访问本角色接口 → 200', own.status === 200, `HTTP=${own.status}`);

  const admin = await req('GET', '/api/admin/enterprise/list', null, token);
  check('PRODUCER 访问 ADMIN 接口 → 403', admin.status === 403, `HTTP=${admin.status}`);

  const dispo = await req('GET', '/api/disposer/product/list', null, token);
  check('PRODUCER 访问 DISPOSER 接口 → 403', dispo.status === 403, `HTTP=${dispo.status}`);

  const anon = await req('GET', '/api/producer/enterprise/info', null, null);
  check('匿名访问受保护接口 → 401', anon.status === 401, `HTTP=${anon.status}`);

  const health = await req('GET', '/actuator/health', null, null);
  check('健康检查仍免认证 → 200', health.status === 200, `HTTP=${health.status}`);

  console.log('\n--- 汇总 ---');
  const passed = results.filter(r => r.pass).length;
  console.log(`${passed}/${results.length} 通过`);
  console.log(`测试账号：${user} / ${ctrlUser}（需清理）`);
  process.exit(passed === results.length ? 0 : 1);
})().catch(e => {
  console.error('脚本执行异常:', e);
  process.exit(2);
});

import { writeFile } from 'node:fs/promises';
const BASE = 'http://localhost:8080';
const suffix = String(Date.now()).slice(-6);
const fails = [];
const out = { suffix, wasteId: null, orderCount: null };

function check(name, ok, detail) {
  console.log((ok ? '  [PASS] ' : '  [FAIL] ') + name + (detail ? '  -> ' + detail : ''));
  if (!ok) fails.push(name);
}
async function call(method, path, opts = {}) {
  const headers = {};
  if (opts.body) headers['Content-Type'] = 'application/json';
  if (opts.token) headers['Authorization'] = 'Bearer ' + opts.token;
  const r = await fetch(BASE + path, { method, headers, body: opts.body ? JSON.stringify(opts.body) : undefined });
  let json = null; try { json = await r.json(); } catch (e) {}
  return { status: r.status, body: json };
}
const code = (r) => (r.body && r.body.code);
const msg  = (r) => (r.body && r.body.message);

console.log('=== P0-1 注册角色白名单 ===');
let r = await call('POST', '/api/auth/register', { body: { username: 'e2e_admin_' + suffix, password: 'P@ssw0rd123', phone: '13800001001', role: 'ADMIN', enterpriseName: 'E2E恶意管理员' } });
check('未登录注册 ADMIN 被拒绝', r.status === 200 && code(r) === 400, 'code=' + code(r) + ' msg=' + msg(r));

const accounts = [['p1','PRODUCER','13800002001'],['p2','PRODUCER','13800002002'],['d1','DISPOSER','13800003001'],['d2','DISPOSER','13800003002'],['d3','DISPOSER','13800003003'],['d4','DISPOSER','13800003004']];
const u = {};
for (const [k, role, phone] of accounts) {
  r = await call('POST', '/api/auth/register', { body: { username: 'e2e_' + k + '_' + suffix, password: 'P@ssw0rd123', phone, role, enterpriseName: 'E2E ' + k } });
  u[k] = { name: 'e2e_' + k + '_' + suffix, token: r.body && r.body.data && r.body.data.token, userId: r.body && r.body.data && r.body.data.userId };
}
check('6 个业务账号注册成功', accounts.every(([k]) => !!u[k].token));

for (const k of ['p1','p2']) {
  r = await call('PUT', '/api/producer/enterprise/info', { token: u[k].token, body: { enterpriseName: 'E2E产废' + k, contactPerson: '张三', contactPhone: '13800002001', industryType: '化工', city: '北京市' } });
  check(k + ' 产废企业信息创建', code(r) === 200, 'code=' + code(r) + ' ' + msg(r));
}
for (const k of ['d1','d2','d3','d4']) {
  r = await call('PUT', '/api/disposer/enterprise/info', { token: u[k].token, body: { enterpriseName: 'E2E处置' + k, contactPerson: '李四', contactPhone: '13800003001', disposalCapacity: 1000, city: '天津市' } });
  check(k + ' 处置企业信息创建', code(r) === 200, 'code=' + code(r) + ' ' + msg(r));
}

console.log('=== P0-2 身份取自 JWT（越权访问） ===');
const wasteName = 'E2E测试固废' + suffix;
r = await call('POST', '/api/producer/waste/publish', { token: u.p1.token, body: { categoryId: 5, wasteName, quantity: 100, unit: '吨', storageAddress: '北京市朝阳区E2E仓库', hazardLevel: 1 } });
check('p1 发布固废', code(r) === 200, 'code=' + code(r) + ' ' + msg(r));
r = await call('GET', '/api/producer/waste/list?page=1&size=20', { token: u.p1.token });
const mine = (r.body && r.body.data && r.body.data.records) || [];
const target = mine.find(x => x.wasteName === wasteName);
out.wasteId = target ? target.id : null;
check('p1 能查到自己的固废', !!out.wasteId, 'id=' + out.wasteId);

r = await call('GET', '/api/producer/waste/list?producerId=1&page=1&size=20', { token: u.p2.token });
const p2list = (r.body && r.body.data && r.body.data.records) || [];
check('p2 携带 producerId=1 参数也无法看到 p1 的固废（参数已失效）', !p2list.some(x => x.wasteName === wasteName), '返回条数=' + p2list.length);

r = await call('PUT', '/api/producer/waste/' + out.wasteId, { token: u.p2.token, body: { categoryId: 5, wasteName: '越权改名' + suffix, quantity: 1, storageAddress: 'x' } });
check('p2 越权修改 p1 的固废被拒绝(403)', code(r) === 403, 'code=' + code(r) + ' msg=' + msg(r));

r = await call('DELETE', '/api/producer/waste/' + out.wasteId, { token: u.p2.token });
check('p2 越权下架 p1 的固废被拒绝(403)', code(r) === 403, 'code=' + code(r) + ' msg=' + msg(r));

console.log('=== P0-3 并发抢单（同一固废） ===');
const body = { wasteId: out.wasteId, disposalMethod: '资源化利用', planContent: 'E2E并发方案', quotedPrice: 5000, agreedQuantity: 100 };
const results = await Promise.all(['d1','d2','d3','d4'].map(k => call('POST', '/api/disposer/plan/submit', { token: u[k].token, body })));
const okCount = results.filter(x => code(x) === 200).length;
const messages = results.map(x => code(x) + ':' + msg(x));
check('4 个并发请求中恰好 1 个成功', okCount === 1, '成功数=' + okCount + ' | ' + messages.join(' ; '));
out.orderCount = okCount;

await writeFile(process.argv[2], JSON.stringify(out));
console.log('');
console.log('SUFFIX=' + suffix + ' WASTE_ID=' + out.wasteId + ' SUCCESS=' + okCount);
console.log(fails.length === 0 ? 'ALL CHECKS PASSED' : ('FAILED CHECKS: ' + fails.join(', ')));
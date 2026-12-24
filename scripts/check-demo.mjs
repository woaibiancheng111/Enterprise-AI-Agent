import assert from 'node:assert/strict';
import { randomUUID } from 'node:crypto';

// 仅操作本机 demo 实例，所有请求经由 Nginx 和业务 API。
const port = Number(process.env.DEMO_PORT || 18081);
assert.ok(Number.isInteger(port) && port > 0 && port <= 65535, 'DEMO_PORT 必须是有效端口');
const base = `http://127.0.0.1:${port}/api/`;
const chatId = randomUUID();

async function request(path, token, body) {
  const headers = {};
  if (token) headers.Authorization = `Bearer ${token}`;
  if (body) headers['Content-Type'] = 'application/json';
  const response = await fetch(base + path, {
    method: body ? 'POST' : 'GET', headers, body: JSON.stringify(body),
    redirect: 'error', signal: AbortSignal.timeout(20000)
  });
  const data = response.headers.get('content-type')?.includes('json')
    ? await response.json() : await response.text();
  return { status: response.status, data };
}

async function login(username) {
  const result = await request('auth/login', null, { username, password: '123456' });
  assert.equal(result.status, 200, `登录失败 ${username}`);
  assert.ok(result.data.token);
  return async (path, body, expected = [200]) => {
    const response = await request(path, result.data.token, body);
    assert.ok(expected.includes(response.status), `${path} 返回 ${response.status}`);
    return response;
  };
}

async function submitTwice(action, conflict) {
  const results = await Promise.all([action(), action()]);
  assert.deepEqual(results.map(result => result.status).sort(), [200, conflict]);
  return results.find(result => result.status === 200).data;
}

const health = await request('enterprise/health');
assert.equal(health.status, 200, '演示环境健康检查失败');
assert.equal(health.data.service, 'enterprise-ai-agent', '请确认演示服务地址');
assert.equal(health.data.demo, true, '请先运行 compose.demo.yml');
const [employee, hr, admin, manager] = await Promise.all(['zhangsan', 'hr_admin', 'admin', 'demo_manager'].map(login));
const chat = async message => (await employee('gateway/tool-chat', { message, chatId })).data;
const overview = async () => (await employee('employees/me/overview')).data;
const metrics = async () => (await hr('enterprise/metrics?days=7')).data;
const initialMetrics = await metrics();

const question = '年假最多能结转几天';
const answer = await chat(question);
assert.equal(answer.searchStrategy, 'bm25+rerank');
assert.ok(answer.citations[0].content.includes('结转 3 天'));
assert.ok(answer.content.includes(answer.citations[0].content));
const stream = (await employee('rag/chat/stream', { message: question })).data;
assert.deepEqual(Array.from(stream.matchAll(/^event:\s*(\w+)/gm), match => match[1]), ['sources', 'chunk', 'done']);
assert.ok(stream.includes('结转 3 天'));
console.log('制度节选、引用与 SSE 事件顺序通过');

const before = await overview();
const balance = before.leaveBalance.annualLeave;
assert.ok(balance > 0, '张三的演示账号需要至少一天年假');
const incomplete = await chat('帮我报销交通费');
assert.equal(incomplete.executionStatus, 'NOT_EXECUTED');
assert.equal(incomplete.confirmationRequired, false);
const missingPurpose = await chat('我想申请交通费报销 80 元');
assert.equal(missingPurpose.executionStatus, 'NOT_EXECUTED');
assert.match(missingPurpose.content, /还差报销说明/);
const expense = await chat('我想申请交通费报销 80 元，说明：12月交通费');
assert.match(expense.content, /80\.00 元/);
assert.match(expense.content, /12月交通费/);
const cancelled = await employee('gateway/tool-chat/cancel', { chatId, confirmationToken: expense.confirmationToken });
assert.equal(cancelled.data.executionStatus, 'CANCELLED');
assert.equal((await overview()).applications.length, before.applications.length);
console.log('信息缺失与报销取消均未写入申请');

const pending = await chat('我明天请 1 天年假，原因：家庭事务');
assert.equal(pending.executionStatus, 'PENDING_CONFIRMATION');
assert.equal((await overview()).leaveBalance.annualLeave, balance);
const confirmed = await submitTwice(() => employee('gateway/tool-chat/confirm', {
  chatId, confirmationToken: pending.confirmationToken
}, [200, 400]), 400);
assert.equal(confirmed.traceId, pending.traceId);
assert.equal(confirmed.executionStatus, 'SUCCEEDED');
const after = await overview();
assert.equal(after.leaveBalance.annualLeave, balance - 1);
const originals = new Set(before.applications.map(row => row.applicationId));
const created = after.applications.filter(row => !originals.has(row.applicationId));
assert.equal(created.length, 1);
const [leave] = created;
assert.equal(leave.status, 'PENDING');
assert.ok(pending.content.includes(leave.startDate));
const reviewed = await submitTwice(() => manager(`workflow/leave/${leave.applicationId}/review`, {
  decision: 'REJECTED', comment: '演示流程结束，退还预占年假'
}, [200, 409]), 409);
assert.equal(reviewed.application.status, 'REJECTED');
assert.equal((await overview()).leaveBalance.annualLeave, balance);
console.log(`并发确认与重复审批通过，年假 ${balance} → ${balance - 1} → ${balance}`);

const tracePath = `audit/trace?traceId=${pending.traceId}`;
const { logs } = (await hr(tracePath)).data;
assert.deepEqual(logs.map(event => event.eventType), [
  'POLICY_DECISION', 'TOOL_INVOCATION', 'TOOL_INVOCATION', 'TOOL_EXECUTION'
]);
assert.ok(logs.every(event => event.traceId === pending.traceId && event.targetEmployeeId === 'E001'));
const redacted = (await admin(tracePath)).data.logs;
assert.equal(redacted.length, logs.length);
for (const row of redacted) {
  assert.equal(row.targetEmployeeId, null);
  assert.equal(row.inputJson, null);
  assert.equal(row.resultSummary, null);
}
console.log('按 Trace ID 回查业务与网关事件，管理员视图已脱敏');

const draft = (await employee('tickets/draft', { message: '申领一个办公鼠标' })).data;
assert.ok(draft.missingFields.length > 0);
const ticket = { ...draft, status: 'READY_TO_SUBMIT', missingFields: [],
  description: '物品名称：鼠标，数量：1，用途：日常办公，期望领取日期：明天' };
const submitted = (await employee('tickets', ticket)).data;
const repeated = (await employee('tickets', ticket)).data;
assert.equal(submitted.ticket.status, 'SUBMITTED');
assert.equal(submitted.ticket.ticketId, repeated.ticket.ticketId);
assert.equal(repeated.message, '该工单已提交');
console.log('工单草稿与重复提交通过');

const finalMetrics = await metrics();
assert.equal(finalMetrics.approvals.total, initialMetrics.approvals.total + 1);
assert.equal(finalMetrics.approvals.failed, initialMetrics.approvals.failed + 1);
assert.equal(finalMetrics.tickets.total, initialMetrics.tickets.total + 1);
// 余额查询、请假、审批和两次幂等工单请求各计一次，网关事件单独审计。
assert.equal(finalMetrics.toolCalls.total, initialMetrics.toolCalls.total + 5);
console.log('运营统计通过，5 次业务调用、1 张申请和 1 张工单');

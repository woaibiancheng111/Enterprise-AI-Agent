<template>
  <section class="operations-workspace">
    <header class="page-heading">
      <div v-if="isHr"><h1>运营与审计</h1><p>查看申请与工具调用汇总，并检索具体操作记录。</p></div>
      <div v-else><h1>全局审计</h1><p>按业务域查找工具调用，展开记录查看决策和执行详情。</p></div>
    </header>

    <div v-if="isHr" class="tab-bar" role="tablist" aria-label="运营管理视图">
      <button role="tab" :aria-selected="activeTab === 'metrics'" @click="showMetrics">运营指标</button>
      <button role="tab" :aria-selected="activeTab === 'audit'" @click="showAudit">工具审计</button>
    </div>

    <section v-if="isHr && activeTab === 'metrics'" class="metrics-view" :aria-busy="metricsLoading">
      <header class="section-toolbar">
        <div><h2>业务概览</h2><p v-if="metrics">{{ metrics.from }} 至 {{ metrics.to }}</p></div>
        <div class="toolbar-actions">
          <label class="sr-only" for="metrics-days">统计日期范围</label>
          <select id="metrics-days" v-model.number="days" :disabled="metricsLoading" @change="loadMetrics">
            <option :value="7">近 7 天</option><option :value="30">近 30 天</option><option :value="90">近 90 天</option>
          </select>
          <button class="secondary-btn" type="button" :disabled="metricsLoading" @click="loadMetrics">
            <RefreshCw :size="15" aria-hidden="true" />{{ metricsLoading ? '更新中…' : '刷新' }}
          </button>
        </div>
      </header>

      <p v-if="metricsError" role="alert" class="error">{{ metricsError }}</p>
      <div v-if="metrics" class="metric-groups">
        <article class="metric-card">
          <header><span class="metric-icon blue"><Wrench :size="17" aria-hidden="true" /></span><div><h3>工具调用</h3><span>记录数</span></div></header>
          <strong>{{ metrics.toolCalls.total }}</strong>
          <div class="metric-bottom"><span class="positive">成功 {{ metrics.toolCalls.successful }}</span><span>失败 {{ metrics.toolCalls.failed }}</span></div>
          <p v-if="metrics.toolCalls.total">成功率 {{ percent(metrics.toolCalls.successful, metrics.toolCalls.total) }}</p>
          <p v-else>当前日期范围暂无工具调用记录</p>
        </article>
        <article class="metric-card">
          <header><span class="metric-icon amber"><Headset :size="17" aria-hidden="true" /></span><div><h3>服务请求</h3><span>记录数</span></div></header>
          <strong>{{ metrics.tickets.total }}</strong>
          <div class="status-line"><span v-for="(count, status) in metrics.tickets.byStatus" :key="status">{{ ticketStatusLabel(status) }} {{ count }}</span></div>
          <p v-if="!metrics.tickets.total">当前日期范围暂无服务请求</p>
        </article>
        <article class="metric-card">
          <header><span class="metric-icon green"><ClipboardCheck :size="17" aria-hidden="true" /></span><div><h3>申请审批</h3><span>请假与报销</span></div></header>
          <strong>{{ metrics.approvals.total }}</strong>
          <div class="status-line"><span v-for="(count, status) in metrics.approvals.byStatus" :key="status">{{ applicationStatusLabel(status) }} {{ count }}</span></div>
          <p v-if="!metrics.approvals.total">当前日期范围暂无申请</p>
        </article>
      </div>

      <section v-if="metrics" class="ranking surface">
        <header><div><h2>常用工具</h2><p>按所选日期范围内的调用次数排序</p></div></header>
        <div v-if="metrics.topTools.length" class="ranking-list">
          <div v-for="(tool, index) in metrics.topTools" :key="tool.toolName" class="ranking-row">
            <span class="rank">{{ index + 1 }}</span><strong>{{ tool.toolName }}</strong>
            <div class="bar-track"><span :style="{ width: barWidth(tool.total) }"></span></div>
            <span class="calls">{{ tool.total }} 次</span><span class="rate">{{ percent(tool.successful, tool.total) }}</span>
          </div>
        </div>
        <p v-else class="empty-state">所选日期范围暂无工具调用。</p>
      </section>
    </section>

    <AuditTrace v-else-if="selectedTrace" :trace-id="selectedTrace" @close="closeTrace" />

    <section v-else class="audit-view surface" :aria-busy="auditLoading">
      <header class="audit-toolbar">
        <form class="audit-filters" @submit.prevent="loadAudit">
          <label class="field"><span>审计域</span>
            <select v-model="domain" :disabled="auditLoading" @change="loadAudit">
              <option v-if="!isHr" value="">全部审计域</option>
              <option v-for="item in domains" :key="item" :value="item">{{ domainLabel(item) }}</option>
            </select>
          </label>
          <label class="field"><span>工具名称</span><input v-model.trim="toolName" placeholder="按工具名称筛选" /></label>
          <label v-if="isHr" class="field"><span>员工工号</span><input v-model.trim="employeeId" placeholder="输入员工工号" /></label>
          <label class="field result-limit"><span>记录数量</span>
            <select v-model.number="limit"><option :value="20">20 条</option><option :value="50">50 条</option><option :value="100">100 条</option><option :value="200">200 条</option></select>
          </label>
          <button class="primary-btn" type="submit" :disabled="auditLoading">{{ auditLoading ? '查询中…' : '查询记录' }}</button>
        </form>
        <form class="trace-search" @submit.prevent="openTrace(traceId)">
          <label for="audit-trace">Trace ID</label>
          <input id="audit-trace" v-model.trim="traceId" type="search" maxlength="64" placeholder="输入完整 ID，跨域查询调用链" />
          <button class="link-button" type="submit" :disabled="!traceId">查看调用链</button>
          <span class="audit-count">{{ logs.length }} 条记录</span>
        </form>
      </header>

      <p v-if="auditError" role="alert" class="error audit-error">{{ auditError }}</p>
      <div class="table-wrap audit-table-wrap">
        <table class="audit-table">
          <thead><tr><th>时间</th><th>工具与事件</th><th>操作人</th><th v-if="isHr">目标员工</th><th>结果</th><th>详情</th></tr></thead>
          <tbody>
            <template v-for="log in logs" :key="log.id">
              <tr class="audit-record">
                <td class="time-cell">{{ formatDate(log.createdAt) }}</td>
                <td class="tool-cell"><strong>{{ log.toolName }}</strong><small>{{ domainLabel(log.domain) }} · {{ eventLabel(log.eventType) }}</small></td>
                <td><span class="mobile-label">操作人 </span>{{ log.actorId }}</td>
                <td v-if="isHr"><span class="mobile-label">目标员工 </span>{{ log.targetEmployeeName }} {{ log.targetEmployeeId || '—' }}</td>
                <td class="result-cell">
                  <span :class="['result-pill', resultTone(log)]">{{ resultLabel(log) }}</span>
                  <small v-if="log.gatewayDecision">{{ decisionLabel(log.gatewayDecision) }}<template v-if="log.riskLevel"> · {{ riskLabel(log.riskLevel) }}</template></small>
                </td>
                <td class="details-cell">
                  <button v-if="log.traceId" type="button" class="link-button" @click="openTrace(log.traceId)">调用链</button>
                  <button class="link-button" type="button" :aria-expanded="expandedLogId === log.id" @click="toggleDetails(log.id)">{{ expandedLogId === log.id ? '收起' : '查看' }}</button>
                </td>
              </tr>
              <tr v-if="expandedLogId === log.id" class="details-row"><td :colspan="isHr ? 6 : 5">
                <div class="decision-details">
                  <span v-if="log.traceId">Trace ID · {{ log.traceId }}</span>
                  <span v-if="log.executionStatus">执行状态 · {{ log.executionStatus }}</span>
                  <span v-if="log.reason">{{ log.reason }}</span>
                </div>
                <div class="log-details"><section><h3>输入</h3><pre>{{ prettyJson(log.inputJson) }}</pre></section><section><h3>返回结果</h3><pre>{{ prettyJson(log.resultSummary) }}</pre></section></div>
              </td></tr>
            </template>
            <tr v-if="!logs.length"><td :colspan="isHr ? 6 : 5" class="empty-state">{{ auditLoading ? '正在加载审计记录…' : '没有符合条件的记录' }}</td></tr>
          </tbody>
        </table>
      </div>
    </section>
  </section>
</template>

<script setup lang="ts">
import { computed, ref, watch } from "vue";
import { useRoute, useRouter } from "vue-router";
import { decisionLabel, eventLabel, resultLabel, resultTone, riskLabel, prettyJson } from "../utils/audit";
import AuditTrace from "../components/AuditTrace.vue";
import {
  ClipboardCheck,
  Headset,
  RefreshCw,
  Wrench
} from "@lucide/vue";
import { extractErrorMessage, getOperationsMetrics, listToolAuditLogs } from "../services/enterpriseApi";
import { applicationStatuses } from "../utils/workflow";
import type { OperationsMetricsResponse, GatewayAuditLog, UserProfile } from "../types/enterprise";

const props = defineProps<{ user: UserProfile }>();
const isHr = computed(() => props.user.role === "HR");
const hrDomains = ["agent-gateway", "employee-service", "workflow"];
const domains = computed(() => isHr.value ? hrDomains : [...hrDomains, "system-admin", "ticket", "knowledge-base", "time"]);

const route = useRoute();
const router = useRouter();
const selectedTrace = computed(() => typeof route.query.traceId === 'string' ? route.query.traceId.trim() : '');
const activeTab = computed(() => isHr.value && !selectedTrace.value && route.query.tab !== 'audit' ? 'metrics' : 'audit');
const metrics = ref<OperationsMetricsResponse | null>(null);
const metricsLoading = ref(false);
const metricsError = ref("");
const days = ref(7);
const logs = ref<GatewayAuditLog[]>([]);
const traceId = ref("");
const domain = ref(isHr.value ? "agent-gateway" : "");
const auditLoading = ref(false);
const auditError = ref("");
const toolName = ref("");
const employeeId = ref("");
const limit = ref(50);
const expandedLogId = ref<number | null>(null);
const maxToolCalls = computed(() => Math.max(1, ...(metrics.value?.topTools.map(tool => tool.total) || [])));

watch([activeTab, selectedTrace], ([tab, trace]) => {
  if (trace) return;
  if (tab === 'metrics') void loadMetrics();
  else void loadAudit();
}, { immediate: true });

async function loadMetrics(): Promise<void> {
  if (!isHr.value || metricsLoading.value) return;
  metricsLoading.value = true;
  metricsError.value = "";
  try {
    metrics.value = await getOperationsMetrics(days.value);
  } catch (error) {
    metrics.value = null;
    metricsError.value = `运营指标加载失败，${extractErrorMessage(error)}`;
  } finally {
    metricsLoading.value = false;
  }
}

function showAudit(): void {
  void router.push({ name: 'operations', query: { tab: 'audit' } });
}

function showMetrics(): void {
  void router.push({ name: 'operations' });
}

function openTrace(id: string): void {
  if (id) void router.push({ name: 'operations', query: { traceId: id } });
}

function closeTrace(): void {
  void router.replace({ name: 'operations', query: { tab: 'audit' } });
}

async function loadAudit(): Promise<void> {
  if (auditLoading.value) return;
  auditLoading.value = true;
  auditError.value = "";
  expandedLogId.value = null;
  logs.value = [];
  try {
    const result = await listToolAuditLogs({
      domain: domain.value || undefined,
      toolName: toolName.value || undefined,
      employeeId: employeeId.value || undefined,
      limit: limit.value
    });
    logs.value = result.logs;
  } catch (error) {
    auditError.value = `审计记录加载失败，${extractErrorMessage(error)}`;
  } finally {
    auditLoading.value = false;
  }
}

function percent(successful: number, total: number): string {
  return total ? `${Math.round(successful / total * 100)}%` : "—";
}

function barWidth(count: number): string {
  return `${Math.max(3, count / maxToolCalls.value * 100)}%`;
}

function ticketStatusLabel(status: string): string {
  const labels: Record<string, string> = { OPEN: "待处理", SUBMITTED: "已提交", CLOSED: "已关闭", RESOLVED: "已解决" };
  return labels[status] || status;
}

function applicationStatusLabel(status: string): string {
  const labels: Record<string, string> = applicationStatuses;
  return labels[status] || status;
}

function domainLabel(domain: string): string {
  const labels: Record<string, string> = { "agent-gateway": "Agent 网关", "system-admin": "系统管理", workflow: "申请流程", "employee-service": "员工服务", "knowledge-base": "知识库", time: "时间工具", ticket: "服务请求" };
  return labels[domain] || domain || "其他";
}

function formatDate(value: string): string {
  const date = new Date(value);
  return Number.isNaN(date.valueOf()) ? value : new Intl.DateTimeFormat("zh-CN", { dateStyle: "medium", timeStyle: "short" }).format(date);
}

function toggleDetails(id: number): void {
  expandedLogId.value = expandedLogId.value === id ? null : id;
}
</script>

<style scoped>
.operations-workspace { min-width: 0; color: var(--ink); }
.tab-bar { display: flex; gap: 20px; margin: -3px 0 17px; border-bottom: 1px solid var(--line); }
.tab-bar button { position: relative; padding: 0 2px 11px; border: 0; color: var(--muted); background: transparent; font-size: 13px; cursor: pointer; }
.tab-bar button[aria-selected="true"] { color: var(--primary); font-weight: 630; }
.tab-bar button[aria-selected="true"]::after { position: absolute; right: 0; bottom: -1px; left: 0; height: 2px; background: var(--primary); content: ""; }
.metrics-view, .audit-view { min-width: 0; }
.section-toolbar, .section-toolbar > div, .toolbar-actions, .ranking > header { display: flex; align-items: center; justify-content: space-between; gap: 12px; }
.section-toolbar { margin-bottom: 15px; }
.section-toolbar h2, .ranking h2 { margin: 0; color: var(--ink); font-size: 15px; font-weight: 640; }
.section-toolbar p, .ranking > header p { margin: 4px 0 0; color: var(--muted); font-size: 11px; }
.toolbar-actions select { min-height: 35px; padding: 0 28px 0 10px; border: 1px solid var(--line-strong); border-radius: 8px; color: var(--ink-secondary); font-size: 12px; }
.metric-groups { display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)); gap: 12px; }
.metric-card { min-width: 0; padding: 16px; border: 1px solid var(--line); border-radius: 11px; background: var(--surface); }
.metric-card header { display: flex; align-items: center; gap: 10px; }
.metric-icon { display: grid; width: 34px; height: 34px; flex: 0 0 34px; place-items: center; border-radius: 9px; }
.metric-icon.blue { color: var(--primary); background: var(--accent-soft); }
.metric-icon.amber { color: var(--warning); background: var(--warning-soft); }
.metric-icon.green { color: var(--success); background: var(--success-soft); }
.metric-card h3 { margin: 0; color: var(--ink-secondary); font-size: 12px; font-weight: 630; }
.metric-card header div > span { display: block; margin-top: 3px; color: var(--muted); font-size: 10px; }
.metric-card > strong { display: block; margin-top: 15px; color: var(--ink); font-size: 28px; font-weight: 640; font-variant-numeric: tabular-nums; }
.metric-bottom, .status-line { display: flex; flex-wrap: wrap; gap: 6px 12px; margin-top: 10px; color: var(--muted); font-size: 10px; }
.positive { color: var(--success); }
.metric-card > p { min-height: 14px; margin: 10px 0 0; color: var(--muted); font-size: 10px; }
.ranking { margin-top: 13px; padding: 17px; }
.ranking > header { margin-bottom: 14px; }
.ranking-list { display: grid; }
.ranking-row { display: grid; grid-template-columns: 23px minmax(130px, 1fr) minmax(90px, 1.3fr) 55px 45px; align-items: center; gap: 10px; min-height: 38px; border-top: 1px solid var(--line); font-size: 11px; }
.rank { color: var(--muted); font-variant-numeric: tabular-nums; }
.ranking-row > strong { overflow: hidden; color: var(--ink-secondary); font-weight: 560; text-overflow: ellipsis; white-space: nowrap; }
.bar-track { height: 5px; overflow: hidden; border-radius: 6px; background: var(--line); }
.bar-track span { display: block; height: 100%; border-radius: inherit; background: var(--accent-deep); }
.calls, .rate { color: var(--muted); text-align: right; font-variant-numeric: tabular-nums; }
.empty-state { padding: 30px 10px; color: var(--muted); font-size: 12px; text-align: center; }
.audit-view { overflow: hidden; }
.audit-toolbar { padding: 15px 17px 11px; border-bottom: 1px solid var(--line); }
.audit-filters { display: flex; flex-wrap: wrap; align-items: flex-end; gap: 11px; }
.audit-filters .field { flex: 1 1 150px; min-width: 100px; }
.audit-filters .field input, .audit-filters .field select { width: 100%; min-height: 36px; padding: 0 10px; border: 1px solid var(--line-strong); border-radius: 8px; font-size: 12px; }
.audit-filters .field span { color: var(--ink-secondary); font-size: 11px; }
.audit-filters .result-limit { flex: 0 0 100px; }
.trace-search { display: flex; align-items: center; gap: 9px; margin-top: 14px; font-size: 12px; color: var(--muted); }
.trace-search input { flex: 1; min-width: 0; max-width: 350px; border: 1px solid var(--line); border-radius: 7px; padding: 8px 10px; font: inherit; }
.trace-search .link-button { font-size: 12px; }
.trace-search button:disabled { color: var(--muted); cursor: default; }
.audit-count { margin-left: auto; color: var(--muted); font-size: 12px; }
.audit-error { margin: 12px 17px 0; }
.audit-table { width: 100%; border-collapse: collapse; color: var(--ink-secondary); font-size: 11px; text-align: left; }
.audit-table th { padding: 11px 14px; border-bottom: 1px solid var(--line); color: var(--muted); background: var(--surface-soft); font-size: 10px; font-weight: 630; white-space: nowrap; }
.audit-table td { max-width: 220px; padding: 12px 14px; border-bottom: 1px solid var(--line); vertical-align: top; overflow-wrap: anywhere; }
.audit-table td strong, .audit-table td small { display: block; }
.audit-table td strong { color: var(--ink); font-weight: 610; }
.audit-table td small { margin-top: 3px; color: var(--muted); font-size: 10px; }
.time-cell { min-width: 135px; white-space: nowrap; }
.mobile-label { display: none; }
.result-pill { display: inline-flex; padding: 4px 7px; border-radius: 16px; font-size: 10px; }
.result-success { color: var(--success); background: var(--success-soft); }
.result-failed { color: var(--danger); background: var(--danger-soft); }
.result-neutral { color: var(--warning); background: var(--warning-soft); }
.decision-details { display: flex; flex-wrap: wrap; gap: 9px 18px; padding: 14px 14px 0; font-size: 12px; }
.link-button { padding: 3px 4px; border: 0; color: var(--primary); background: transparent; font-size: 11px; cursor: pointer; }
.link-button:hover { text-decoration: underline; }
.details-row td { max-width: none; padding: 0; background: var(--surface-soft); }
.log-details { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 14px; padding: 14px; }
.log-details h3 { margin: 0 0 7px; color: var(--muted); font-size: 10px; font-weight: 620; }
.log-details pre { max-height: 200px; margin: 0; overflow: auto; padding: 10px; border: 1px solid var(--line); border-radius: 7px; background: var(--surface); color: var(--ink-secondary); font-size: 10px; white-space: pre-wrap; overflow-wrap: anywhere; }
.sr-only { position: absolute; width: 1px; height: 1px; overflow: hidden; clip: rect(0, 0, 0, 0); white-space: nowrap; }

@media (max-width: 780px) {
  .metric-groups { grid-template-columns: minmax(0, 1fr); }
  .metric-card { display: grid; grid-template-columns: 1fr auto; align-items: center; gap: 0 10px; }
  .metric-card > strong { grid-column: 2; grid-row: 1; margin: 0; }
  .metric-bottom, .status-line, .metric-card > p { grid-column: 1 / -1; }
  .audit-filters { flex-wrap: wrap; }
  .audit-filters .field { flex-basis: 135px; }
  .audit-filters > button { flex: 1 0 100%; }
}
@media (max-width: 540px) {
  .section-toolbar { align-items: flex-start; flex-direction: column; }
  .toolbar-actions { width: 100%; }
  .toolbar-actions select, .toolbar-actions button { flex: 1; }
  .ranking-row { grid-template-columns: 18px minmax(95px, 1fr) minmax(50px, .8fr) 45px; gap: 7px; }
  .ranking-row .calls { display: none; }
}
@media (max-width: 680px) {
  .audit-count { display: none; }
  .details-cell button { display: block; margin-left: auto; }
  .audit-table, .audit-table tbody, .audit-table tr, .audit-table td { display: block; }
  .audit-table thead { display: none; }
  .audit-table .audit-record { display: grid; grid-template-columns: minmax(0, 1fr) auto; align-items: center; gap: 6px 12px; padding: 14px 17px; border-bottom: 1px solid var(--line); }
  .audit-record td { max-width: none; padding: 0; border: none; font-size: 12px; }
  .audit-table .tool-cell { grid-row: 1; }
  .tool-cell strong { font-size: 13px; }
  .audit-record .result-cell { grid-area: 1 / 2; }
  .audit-record .details-cell { grid-area: 2 / 2 / 5; }
  .audit-record .link-button { padding: 9px 0; font-size: 13px; }
  .mobile-label { display: inline; color: var(--muted); }
  .log-details { grid-template-columns: minmax(0, 1fr); }
}
</style>

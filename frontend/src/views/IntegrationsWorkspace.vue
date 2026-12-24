<template>
  <section class="integration-workspace">
    <header class="page-heading"><div><h1>系统集成</h1><p>查看 MCP 服务配置与已注册工具。</p></div>
      <button class="secondary-btn" type="button" :disabled="loading" @click="refresh">
        <RefreshCw :size="15" :class="{ spinning: loading }" aria-hidden="true" />{{ loading ? '正在读取…' : '刷新' }}
      </button>
    </header>
    <p v-if="error" role="alert" class="error">{{ error }}</p>

    <section class="integration-status surface" :aria-busy="loading">
      <div class="status-symbol"><Blocks :size="20" aria-hidden="true" /></div>
      <div class="status-copy">
        <h2>{{ status?.serverName || 'MCP 服务' }}</h2>
        <p>{{ status ? '当前应用的 MCP 服务配置' : loading ? '正在读取服务配置…' : '尚未获取服务配置' }}</p>
      </div>
      <span v-if="status" :class="['service-badge', status.enabled ? 'enabled' : 'disabled']"><i></i>{{ status.enabled ? '已启用' : '已停用' }}</span>
      <dl v-if="status" class="status-details">
        <div><dt>执行模式</dt><dd>{{ status.serverType }}</dd></div>
        <div><dt>已注册工具</dt><dd>{{ status.toolCount }}</dd></div>
        <div><dt>工具领域</dt><dd>{{ status.domains.length ? status.domains.map(domainLabel).join('、') : '暂无' }}</dd></div>
        <div><dt>读取时间</dt><dd>{{ formatDate(status.checkedAt) }}</dd></div>
      </dl>
    </section>

    <DeliveryStatus />
    <section class="tools-section">
      <header class="section-header"><h2>已注册工具</h2><span>{{ tools.length }} 项</span></header>
      <div v-if="loading && !tools.length" class="empty">正在读取工具注册信息…</div>
      <div v-else-if="!tools.length" class="empty surface">没有可用的 MCP 工具。</div>
      <div v-else class="tool-grid">
        <article v-for="tool in tools" :key="tool.name" class="tool-card surface">
          <header><span class="tool-icon"><Wrench :size="15" aria-hidden="true" /></span><span class="domain-badge">{{ domainLabel(tool.domain) }}</span></header>
          <h3>{{ tool.name }}</h3>
          <p>{{ tool.description }}</p>
          <details><summary>查看参数结构</summary><pre>{{ formatSchema(tool.inputSchema) }}</pre></details>
        </article>
      </div>
    </section>
  </section>
</template>

<script setup lang="ts">
import DeliveryStatus from "../components/DeliveryStatus.vue";
import { onMounted, ref } from "vue";
import { Blocks, RefreshCw, Wrench } from "@lucide/vue";
import { extractErrorMessage, getMcpStatus, listMcpTools } from "../services/enterpriseApi";
import type { McpStatus, McpToolCard, UserProfile } from "../types/enterprise";

defineProps<{ user: UserProfile }>();
const loading = ref(false);
const error = ref("");
const status = ref<McpStatus | null>(null);
const tools = ref<McpToolCard[]>([]);

onMounted(refresh);

async function refresh(): Promise<void> {
  if (loading.value) return;
  loading.value = true;
  error.value = "";
  try {
    const [currentStatus, currentTools] = await Promise.all([getMcpStatus(), listMcpTools()]);
    status.value = currentStatus;
    tools.value = currentTools;
  } catch (cause) {
    error.value = `集成状态加载失败，${extractErrorMessage(cause)}`;
  } finally {
    loading.value = false;
  }
}

function domainLabel(domain: string): string {
  const labels: Record<string, string> = {
    "employee-service": "员工服务",
    "knowledge-base": "知识库",
    time: "时间工具",
    general: "通用"
  };
  return labels[domain] || domain || "其他";
}

function formatDate(value: string): string {
  const date = new Date(value);
  return Number.isNaN(date.valueOf()) ? value : new Intl.DateTimeFormat("zh-CN", { dateStyle: "medium", timeStyle: "short" }).format(date);
}

function formatSchema(value: string): string {
  try { return JSON.stringify(JSON.parse(value), null, 2); }
  catch { return value || "暂无参数结构"; }
}
</script>

<style scoped>
.integration-workspace { min-width: 0; color: var(--ink); }
.page-heading > button { flex: 0 0 auto; }
.integration-status { display: grid; grid-template-columns: 45px minmax(0, 1fr) auto; align-items: center; gap: 0 13px; padding: 19px; }
.status-symbol { display: grid; width: 42px; height: 42px; place-items: center; border: 1px solid var(--accent); border-radius: 10px; color: var(--primary); background: var(--accent-soft); }
.status-copy h2 { margin: 0; color: var(--ink); font-size: 14px; font-weight: 640; overflow-wrap: anywhere; }
.status-copy p { margin: 5px 0 0; color: var(--muted); font-size: 11px; line-height: 1.5; }
.service-badge { display: inline-flex; align-items: center; gap: 6px; padding: 5px 8px; border-radius: 20px; font-size: 10px; white-space: nowrap; }
.service-badge i { width: 6px; height: 6px; border-radius: 50%; background: currentColor; }
.service-badge.enabled { color: var(--success); background: var(--success-soft); }
.service-badge.disabled { color: var(--danger); background: var(--danger-soft); }
.status-details { display: grid; grid-column: 1 / -1; grid-template-columns: repeat(4, minmax(0, 1fr)); gap: 14px; margin: 19px 0 0; padding-top: 15px; border-top: 1px solid var(--line); }
.status-details div { min-width: 0; }
.status-details dt { color: var(--muted); font-size: 10px; }
.status-details dd { margin: 5px 0 0; color: var(--ink-secondary); font-size: 11px; line-height: 1.5; overflow-wrap: anywhere; }
.tools-section { margin-top: 24px; }
.section-header { display: flex; align-items: baseline; justify-content: space-between; margin-bottom: 12px; }
.section-header h2 { margin: 0; color: var(--ink); font-size: 15px; font-weight: 640; }
.section-header > span { color: var(--muted); font-size: 11px; }
.tool-grid { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 11px; }
.tool-card { min-width: 0; padding: 15px; }
.tool-card header { display: flex; align-items: center; justify-content: space-between; gap: 10px; }
.tool-icon { display: grid; width: 29px; height: 29px; place-items: center; border-radius: 8px; color: var(--primary); background: var(--primary-soft); }
.domain-badge { padding: 4px 7px; border-radius: 16px; color: var(--ink-secondary); background: var(--surface-soft); font-size: 10px; }
.tool-card h3 { margin: 12px 0 6px; color: var(--ink); font-size: 12px; font-weight: 640; overflow-wrap: anywhere; }
.tool-card > p { min-height: 34px; margin: 0; color: var(--muted); font-size: 11px; line-height: 1.6; overflow-wrap: anywhere; }
.tool-card details { margin-top: 10px; border-top: 1px solid var(--line); }
.tool-card summary { padding-top: 10px; color: var(--muted); font-size: 10px; cursor: pointer; }
.tool-card pre { max-height: 190px; overflow: auto; margin: 10px 0 0; padding: 10px; border: 1px solid var(--line); border-radius: 7px; background: var(--surface-soft); color: var(--ink-secondary); font-size: 9px; white-space: pre-wrap; overflow-wrap: anywhere; }
.empty { padding: 25px; color: var(--muted); font-size: 12px; text-align: center; }
.spinning { animation: spin 1s linear infinite; }
@keyframes spin { to { transform: rotate(360deg); } }
@media (max-width: 740px) { .status-details { grid-template-columns: repeat(2, minmax(0, 1fr)); } .tool-grid { grid-template-columns: minmax(0, 1fr); } }
@media (max-width: 480px) { .integration-status { grid-template-columns: 38px minmax(0, 1fr); gap: 0 9px; padding: 14px; } .status-symbol { width: 36px; height: 36px; } .service-badge { grid-column: 2; justify-self: start; margin-top: 9px; } }
@media (prefers-reduced-motion: reduce) { .spinning { animation: none; } }
</style>

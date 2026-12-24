<template>
  <section class="surface trace-panel" :aria-busy="loading">
    <header>
      <button type="button" class="back" @click="emit('close')"><ArrowLeft :size="16" />审计列表</button>
      <button type="button" class="secondary-btn" :disabled="loading" @click="refresh++"><RefreshCw :size="14" />刷新</button>
    </header>
    <h2>调用链 <span v-if="events.length">{{ events.length }} 个事件</span></h2>
    <code>Trace ID · {{ traceId }}</code>
    <p v-if="loading" class="empty-state" role="status">正在读取审计记录…</p>
    <p v-else-if="error" class="error" role="alert">{{ error }}</p>
    <p v-else-if="!events.length" class="empty-state">没有可查看的记录，请核对 Trace ID。</p>
    <ol v-else>
      <li v-for="event in events" :key="event.id" :class="resultTone(event)">
        <div class="event-title">
          <strong>{{ eventLabel(event.eventType) }}</strong>
          <span>{{ resultLabel(event) }}</span>
          <time :datetime="event.createdAt">{{ event.createdAt.replace('T', ' ') }}</time>
        </div>
        <p class="metadata">{{ event.toolName }} · {{ event.domain }} · 操作人 {{ event.actorId }}
          <template v-if="event.targetEmployeeId"> · {{ event.targetEmployeeName }} {{ event.targetEmployeeId }}</template>
        </p>
        <p v-if="event.reason">{{ event.reason }}</p>
        <details v-if="event.inputJson || event.resultSummary">
          <summary>输入与结果</summary>
          <pre v-if="event.inputJson">{{ prettyJson(event.inputJson) }}</pre>
          <pre v-if="event.resultSummary">{{ prettyJson(event.resultSummary) }}</pre>
        </details>
      </li>
    </ol>
  </section>
</template>

<script setup lang="ts">
import { ref, watch } from 'vue';
import { ArrowLeft, RefreshCw } from '@lucide/vue';
import { extractErrorMessage, getAuditTrace } from '../services/enterpriseApi';
import { eventLabel, resultLabel, resultTone, prettyJson } from "../utils/audit";
import type { GatewayAuditLog } from '../types/enterprise';

const props = defineProps<{ traceId: string }>();
const emit = defineEmits<{ close: [] }>();
const loading = ref(false);
const error = ref('');
const refresh = ref(0);
const events = ref<GatewayAuditLog[]>([]);

watch([() => props.traceId, refresh], async ([id], _, onCleanup) => {
  const controller = new AbortController();
  onCleanup(() => controller.abort());
  loading.value = true;
  error.value = '';
  events.value = [];
  try {
    const result = await getAuditTrace(id, controller.signal);
    if (!controller.signal.aborted) events.value = result.logs;
  } catch (cause) {
    if (!controller.signal.aborted) error.value = extractErrorMessage(cause);
  } finally {
    if (!controller.signal.aborted) loading.value = false;
  }
}, { immediate: true });
</script>

<style scoped>
.trace-panel { padding: clamp(16px, 3vw, 30px); overflow-wrap: anywhere; }
header, .event-title, button { display: flex; align-items: center; gap: 8px; }
header { justify-content: space-between; }
.back { color: var(--primary); border: 0; padding: 6px 0; background: none; font-size: 13px; cursor: pointer; }
h2 { margin: 22px 0 7px; font-size: 20px; }
h2 span, code, .metadata, time { color: var(--muted); font-size: 12px; font-weight: 400; }
h2 span { margin-left: 8px; }
ol { margin: 28px 0 0 6px; list-style: none; padding: 0; }
li { position: relative; padding: 0 0 26px 24px; font-size: 13px; line-height: 1.6; }
li:not(:last-child)::before { content: ''; position: absolute; left: 0; top: 10px; bottom: -10px; border-left: 1px solid var(--line-strong); }
li::after { content: ''; position: absolute; top: 6px; left: -4px; width: 9px; height: 9px; border-radius: 50%; background: var(--tone); box-shadow: 0 0 0 4px var(--surface); }
.result-success { --tone: var(--success); }
.result-failed { --tone: var(--danger); }
.result-neutral { --tone: var(--warning); }
.event-title { flex-wrap: wrap; }
.event-title strong { font-size: 15px; }
.event-title span { color: var(--tone); }
time { margin-left: auto; font-variant-numeric: tabular-nums; }
p { margin: 6px 0; }
summary { cursor: pointer; color: var(--primary); font-size: 12px; }
pre { white-space: pre-wrap; padding: 12px; border-radius: 6px; background: var(--surface-soft); font-size: 12px; }
@media (max-width: 620px) { time { width: 100%; } }
</style>

<template>
  <article
    :class="['decision-card', response.executionStatus.toLowerCase(), { 'card-busy': busy }]"
    :data-status="response.executionStatus"
  >
    <header>
      <strong>{{ status }}</strong>
      <span>{{ riskLabel(response.riskLevel) }} · {{ decisionLabel(response.decision) }}</span>
    </header>
    <p
      v-if="response.reason && response.executionStatus !== 'NOT_EXECUTED' && !response.content?.includes(response.reason)"
      class="reason"
    >
      {{ response.reason }}
    </p>
    <dl class="meta-grid">
      <div><dt>工具</dt><dd>{{ response.toolName || '—' }}</dd></div>
      <div v-if="response.targetEmployeeId || response.targetEmployeeName">
        <dt>目标员工</dt>
        <dd>{{ response.targetEmployeeName }} {{ response.targetEmployeeId }}</dd>
      </div>
    </dl>
    <div class="decision-body">
      <KnowledgeAnswerCard
        v-if="!invalidConfirmation"
        class="message-stream"
        :content="response.content"
        :citations="response.citations"
        :rewritten-query="response.rewrittenQuery"
        :search-strategy="response.searchStrategy"
        :retrieval-time-ms="response.retrievalTimeMs"
      />
    </div>
    <footer v-if="response.confirmationRequired && response.confirmationToken">
      <small v-if="response.expiresAt">有效期至 {{ new Date(response.expiresAt).toLocaleString('zh-CN', { hour12: false }) }}</small>
      <div class="actions">
        <button class="primary-btn" type="button" :disabled="busy" @click="emit('confirm')">确认执行</button>
        <button class="secondary-btn" type="button" :disabled="busy" @click="emit('cancel')">取消操作</button>
      </div>
    </footer>
  </article>
</template>

<script setup lang="ts">
import { computed } from "vue";
import type { GatewayToolResponse } from "../types/enterprise";
import { decisionLabel, riskLabel } from "../utils/audit";
import KnowledgeAnswerCard from "./KnowledgeAnswerCard.vue";

const props = defineProps<{ response: GatewayToolResponse; busy: boolean }>();
const emit = defineEmits<{ confirm: []; cancel: [] }>();
const invalidConfirmation = computed(() => props.response.confirmationRequired && !props.response.confirmationToken);

const status = computed(() => {
  if (invalidConfirmation.value) return "确认已失效";
  if (props.response.executionStatus === "NOT_EXECUTED" && props.response.decision === "NEED_CONFIRMATION") return "请补充申请信息";
  if (props.response.decision === "DENY") return "请求已拦截";
  const labels: Record<string, string> = {
    NOT_EXECUTED: "未执行",
    PENDING_CONFIRMATION: "等待二次确认",
    CANCELLED: "操作已取消",
    SUCCEEDED: "执行成功",
    FAILED: "执行失败"
  };
  return labels[props.response.executionStatus] || props.response.executionStatus;
});
</script>

<style scoped>
.decision-card {
  --tone: var(--muted);
  padding: 16px 18px;
  border: 1px solid var(--line);
  border-left: 4px solid var(--tone);
  border-radius: var(--radius-md);
  overflow-wrap: anywhere;
  word-break: break-word;
  background: var(--surface);
  box-shadow: var(--shadow-sm);
  transition:
    border-color var(--duration-normal) var(--ease-out),
    box-shadow var(--duration-normal) var(--ease-out),
    background var(--duration-normal) var(--ease-out);
}

.decision-card.succeeded { --tone: var(--success); background: linear-gradient(180deg, var(--success-soft) 0%, var(--surface) 42%); }
.decision-card.failed,
.decision-card.not_executed { --tone: var(--danger); }
.decision-card.pending_confirmation { --tone: var(--warning); background: linear-gradient(180deg, var(--warning-soft) 0%, var(--surface) 38%); }
.decision-card.cancelled { --tone: var(--muted); }

.card-busy {
  opacity: 0.94;
  pointer-events: none;
}

header, footer, .actions {
  display: flex;
  align-items: center;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 8px;
}

header {
  color: var(--tone);
  font-size: 14px;
  animation: fade-rise var(--duration-normal) var(--ease-out);
}

header span, footer small { font-size: 11px; color: var(--muted); }

.reason {
  margin: 10px 0 0;
  font-size: 12px;
  line-height: 1.65;
  color: var(--muted);
}

.meta-grid {
  display: flex;
  flex-wrap: wrap;
  gap: 12px 24px;
  margin: 14px 0 0;
  padding: 12px 0;
  border-block: 1px solid var(--line);
  font-size: 12px;
}

dt { color: var(--muted); }
dd { margin: 4px 0 0; font-weight: 580; color: var(--ink-secondary); }

.decision-body {
  margin-top: 4px;
  max-width: 100%;
  line-height: 1.75;
}

.decision-body :deep(.answer-body) {
  font-size: 13px;
  line-height: 1.85;
}

.decision-body :deep(p),
.decision-body :deep(li) {
  overflow-wrap: anywhere;
  word-break: break-word;
}

footer {
  margin-top: 14px;
  padding-top: 14px;
  border-top: 1px solid var(--line);
  color: var(--muted);
}

.actions button { min-height: 36px; font-size: 12px; }

@media (max-width: 450px) {
  .decision-card { padding: 13px; }
  .actions { width: 100%; }
  .actions button { flex: 1; }
}
</style>
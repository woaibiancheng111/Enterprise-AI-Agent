<template>
  <article :class="['decision-card', response.executionStatus.toLowerCase()]">
    <header>
      <strong>{{ status }}</strong>
      <span>{{ riskLabel(response.riskLevel) }} · {{ decisionLabel(response.decision) }}</span>
    </header>
    <p v-if="response.reason && response.executionStatus !== 'NOT_EXECUTED' && !response.content?.includes(response.reason)" class="reason">{{ response.reason }}</p>
    <dl>
      <div><dt>工具</dt><dd>{{ response.toolName || '—' }}</dd></div>
      <div v-if="response.targetEmployeeId || response.targetEmployeeName">
        <dt>目标员工</dt><dd>{{ response.targetEmployeeName }} {{ response.targetEmployeeId }}</dd>
      </div>
    </dl>
    <KnowledgeAnswerCard
      v-if="!invalidConfirmation"
      :content="response.content"
      :citations="response.citations"
      :rewritten-query="response.rewrittenQuery"
      :search-strategy="response.searchStrategy"
      :retrieval-time-ms="response.retrievalTimeMs"
    />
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
.decision-card { --tone: var(--muted); padding: 14px 16px; border: 1px solid var(--line); border-left: 3px solid var(--tone); border-radius: 9px; overflow-wrap: anywhere; }
.succeeded { --tone: var(--success); }
.failed, .not_executed { --tone: var(--danger); }
.pending_confirmation { --tone: #966214; }
header, footer, .actions { display: flex; align-items: center; justify-content: space-between; flex-wrap: wrap; gap: 8px; }
header { color: var(--tone); font-size: 14px; }
header span, footer small { font-size: 11px; }
.reason { margin: 8px 0 0; font-size: 12px; line-height: 1.6; color: var(--muted); }
dl { display: flex; flex-wrap: wrap; gap: 10px 22px; margin: 12px 0; padding: 10px 0; border-block: 1px solid #edf0f4; font-size: 12px; }
dt { color: var(--muted); }
dd { margin: 4px 0 0; font-weight: 580; }
footer { margin-top: 12px; padding-top: 12px; border-top: 1px solid var(--line); color: var(--muted); }
.actions button { min-height: 33px; font-size: 12px; }
@media (max-width: 450px) { .decision-card { padding: 11px; } .actions button { padding: 0 9px; } }
</style>

<template>
  <article :class="['decision-card', decisionTone]">
    <header class="decision-header">
      <div class="decision-title">
        <span class="decision-icon" aria-hidden="true">
          <component :is="decisionIcon" :size="18" :stroke-width="2" />
        </span>
        <div>
          <span class="eyebrow">GATEWAY DECISION</span>
          <strong>{{ decisionLabel }}</strong>
        </div>
      </div>
      <span :class="['risk-badge', response.riskLevel.toLowerCase()]">
        {{ response.riskLevel }}
      </span>
    </header>

    <p class="decision-reason">{{ response.reason }}</p>

    <dl class="decision-meta">
      <div>
        <dt>工具</dt>
        <dd>{{ response.toolName }}</dd>
      </div>
      <div>
        <dt>目标员工</dt>
        <dd class="employee-target">
          <span>{{ response.targetEmployeeName || response.targetEmployeeId || "-" }}</span>
          <small v-if="response.targetEmployeeName && response.targetEmployeeId">
            {{ response.targetEmployeeId }}
          </small>
        </dd>
      </div>
      <div>
        <dt>策略决策</dt>
        <dd>{{ response.decision }}</dd>
      </div>
      <div>
        <dt>执行状态</dt>
        <dd>{{ executionLabel }}</dd>
      </div>
    </dl>

    <div class="trace-row">
      <span>TRACE ID</span>
      <code>{{ response.traceId }}</code>
    </div>

    <div class="decision-content" v-html="renderMarkdown(response.content)"></div>

    <section v-if="response.citations?.length" class="evidence-block">
      <header>
        <div>
          <span>RETRIEVAL EVIDENCE</span>
          <strong>{{ response.searchStrategy || "hybrid" }}</strong>
        </div>
        <small>{{ response.retrievalTimeMs ?? 0 }} ms</small>
      </header>
      <p v-if="response.rewrittenQuery" class="rewritten-query">
        查询改写：{{ response.rewrittenQuery }}
      </p>
      <div class="citation-list">
        <article v-for="citation in response.citations" :key="`${citation.sourceFile}-${citation.highlight}`">
          <div>
            <strong>{{ citation.sourceFile }}</strong>
            <span>{{ formatScore(citation.score) }}</span>
          </div>
          <p>{{ citation.highlight }}</p>
        </article>
      </div>
    </section>

    <div v-if="response.confirmationRequired && response.confirmationToken" class="confirm-row">
      <div>
        <span>一次性确认令牌</span>
        <strong>{{ confirmed ? "已消费" : "等待当前用户确认" }}</strong>
        <small>{{ formatExpiry(response.expiresAt) }}</small>
      </div>
      <div class="confirm-actions">
        <button
          type="button"
          :disabled="busy || confirmed"
          title="确认执行该高风险工具"
          @click="emit('confirm', response.confirmationToken)"
        >
          <CircleCheck :size="17" />
          {{ confirmed ? "已确认" : "确认执行" }}
        </button>
        <button
          type="button"
          class="cancel-button"
          :disabled="busy || confirmed"
          title="取消该高风险工具操作"
          @click="emit('cancel', response.confirmationToken)"
        >
          <CircleX :size="17" />
          取消操作
        </button>
      </div>
    </div>
  </article>
</template>

<script setup lang="ts">
import { computed, type Component } from "vue";
import { CircleCheck, CircleX, Clock3, ShieldX, TriangleAlert } from "@lucide/vue";
import DOMPurify from "dompurify";
import { marked } from "marked";
import type { GatewayToolResponse } from "../types/enterprise";

const props = defineProps<{
  response: GatewayToolResponse;
  busy: boolean;
  confirmed: boolean;
}>();

const emit = defineEmits<{
  confirm: [token: string];
  cancel: [token: string];
}>();

marked.setOptions({ gfm: true, breaks: true });

const decisionTone = computed(() => {
  if (props.response.executionStatus === "CANCELLED") return "cancelled";
  return props.response.decision.toLowerCase().replace(/_/g, "-");
});

const decisionLabel = computed(() => {
  if (props.response.executionStatus === "CANCELLED") return "操作已取消";
  if (props.response.decision === "ALLOW") return "策略已放行";
  if (props.response.decision === "DENY") return "请求已拦截";
  if (props.response.decision === "NEED_CONFIRMATION") return "等待二次确认";
  return props.response.decision;
});

const executionLabel = computed(() => {
  const labels: Record<string, string> = {
    NOT_EXECUTED: "未执行",
    PENDING_CONFIRMATION: "等待确认",
    CANCELLED: "已取消",
    SUCCEEDED: "执行成功",
    FAILED: "执行失败"
  };
  return labels[props.response.executionStatus] || props.response.executionStatus;
});

const decisionIcon = computed<Component>(() => {
  if (props.response.executionStatus === "CANCELLED") return CircleX;
  if (props.response.decision === "DENY") return ShieldX;
  if (props.response.executionStatus === "FAILED") return CircleX;
  if (props.response.decision === "NEED_CONFIRMATION") return Clock3;
  if (props.response.decision === "ALLOW") return CircleCheck;
  return TriangleAlert;
});

function renderMarkdown(markdown: string): string {
  return DOMPurify.sanitize(marked.parse(markdown || "") as string);
}

function formatExpiry(value: string | null): string {
  if (!value) return "";
  const parsed = new Date(value);
  if (Number.isNaN(parsed.getTime())) return `有效期至 ${value}`;
  return `有效期至 ${parsed.toLocaleString("zh-CN", { hour12: false })}`;
}

function formatScore(score: number): string {
  return `${Math.round(Math.max(0, score) * 100)}%`;
}
</script>

<style scoped>
.decision-card {
  border: 1px solid #dce2dc;
  border-left: 4px solid #16734a;
  border-radius: 6px;
  background: #ffffff;
  padding: 16px;
}

.decision-card.deny {
  border-left-color: #b33a3a;
}

.decision-card.cancelled {
  border-left-color: #747b76;
}

.decision-card.need-confirmation {
  border-left-color: #a56312;
}

.decision-header,
.decision-title,
.confirm-row {
  display: flex;
  align-items: center;
}

.decision-header,
.confirm-row {
  justify-content: space-between;
  gap: 16px;
}

.decision-title {
  min-width: 0;
  gap: 10px;
}

.decision-icon {
  display: grid;
  flex: 0 0 34px;
  width: 34px;
  height: 34px;
  place-items: center;
  border-radius: 50%;
  color: #16734a;
  background: #e9f4ed;
}

.deny .decision-icon {
  color: #b33a3a;
  background: #fbecec;
}

.cancelled .decision-icon {
  color: #5c645f;
  background: #eef0ee;
}

.need-confirmation .decision-icon {
  color: #a56312;
  background: #fff3df;
}

.eyebrow,
.trace-row span,
.confirm-row span {
  display: block;
  color: #6b776f;
  font-size: 11px;
  font-weight: 700;
  line-height: 1.3;
  letter-spacing: 0;
}

.decision-title strong {
  display: block;
  margin-top: 2px;
  color: #17211b;
  font-size: 15px;
  line-height: 1.35;
}

.risk-badge {
  flex: 0 0 auto;
  border-radius: 4px;
  padding: 4px 7px;
  color: #16603f;
  background: #e7f3eb;
  font-size: 11px;
  font-weight: 800;
}

.risk-badge.medium {
  color: #81500e;
  background: #fff0d5;
}

.risk-badge.high {
  color: #a12f2f;
  background: #fbe8e8;
}

.decision-reason {
  margin: 12px 0 0;
  color: #4c5a51;
  font-size: 13px;
  line-height: 1.6;
}

.decision-meta {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  margin: 14px 0 0;
  border-top: 1px solid #e6eae6;
  border-bottom: 1px solid #e6eae6;
}

.decision-meta div {
  min-width: 0;
  padding: 11px 10px 11px 0;
}

.decision-meta div + div {
  border-left: 1px solid #e6eae6;
  padding-left: 10px;
}

.decision-meta dt {
  color: #78837b;
  font-size: 11px;
}

.decision-meta dd {
  overflow: hidden;
  margin: 4px 0 0;
  color: #263129;
  font-family: "Cascadia Code", Consolas, monospace;
  font-size: 12px;
  font-weight: 700;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.employee-target span,
.employee-target small {
  display: block;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.employee-target span {
  font-family: inherit;
}

.employee-target small {
  margin-top: 2px;
  color: #7a857d;
  font-size: 10px;
  font-weight: 600;
}

.trace-row {
  display: grid;
  grid-template-columns: 70px minmax(0, 1fr);
  align-items: start;
  gap: 8px;
  margin-top: 12px;
}

.trace-row code {
  color: #3f4d44;
  font-family: "Cascadia Code", Consolas, monospace;
  font-size: 11px;
  line-height: 1.5;
  overflow-wrap: anywhere;
}

.decision-content {
  margin-top: 13px;
  color: #2f3a33;
  font-size: 13px;
  line-height: 1.65;
}

.evidence-block {
  margin-top: 14px;
  border-top: 1px solid #e1e7e2;
  padding-top: 13px;
}

.evidence-block > header,
.citation-list article > div {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
}

.evidence-block > header span {
  display: block;
  color: #6b776f;
  font-size: 10px;
  font-weight: 800;
}

.evidence-block > header strong,
.evidence-block > header small {
  color: #176641;
  font-family: "Cascadia Code", Consolas, monospace;
  font-size: 11px;
}

.rewritten-query {
  margin: 8px 0 0;
  color: #59665e;
  font-size: 11px;
}

.citation-list {
  display: grid;
  gap: 8px;
  margin-top: 10px;
}

.citation-list article {
  border-left: 2px solid #70a987;
  background: #f5f8f5;
  padding: 9px 10px;
}

.citation-list article strong,
.citation-list article span {
  font-size: 11px;
}

.citation-list article span {
  color: #176641;
  font-family: "Cascadia Code", Consolas, monospace;
  font-weight: 800;
}

.citation-list article p {
  margin: 5px 0 0;
  color: #536058;
  font-size: 11px;
  line-height: 1.5;
}

.decision-content :deep(p) {
  margin: 0 0 8px;
}

.decision-content :deep(p:last-child) {
  margin-bottom: 0;
}

.decision-content :deep(ul) {
  margin: 6px 0;
  padding-left: 20px;
}

.decision-content :deep(code) {
  border-radius: 3px;
  padding: 2px 4px;
  color: #145f3d;
  background: #edf3ee;
  font-family: "Cascadia Code", Consolas, monospace;
}

.confirm-row {
  margin-top: 14px;
  border-top: 1px solid #ead9bc;
  background: #fff9ef;
  padding: 13px;
}

.confirm-row strong,
.confirm-row small {
  display: block;
}

.confirm-row strong {
  margin-top: 3px;
  color: #5f3f12;
  font-size: 13px;
}

.confirm-row small {
  margin-top: 3px;
  color: #856c46;
  font-size: 11px;
}

.confirm-row button {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 7px;
  min-width: 112px;
  min-height: 38px;
  border: 0;
  border-radius: 5px;
  color: #ffffff;
  background: #166a45;
  padding: 8px 12px;
  font-weight: 700;
  cursor: pointer;
}

.confirm-row button:disabled {
  cursor: not-allowed;
  opacity: 0.55;
}

.confirm-row .cancel-button {
  color: #7b3434;
  background: #f8e8e8;
}

.confirm-actions {
  display: flex;
  flex-wrap: wrap;
  justify-content: flex-end;
  gap: 8px;
}

@media (max-width: 680px) {
  .decision-meta {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }

  .decision-meta div:nth-child(3) {
    border-left: 0;
    border-top: 1px solid #e6eae6;
    padding-left: 0;
  }

  .decision-meta div:nth-child(4) {
    border-top: 1px solid #e6eae6;
  }

  .confirm-row {
    align-items: stretch;
    flex-direction: column;
  }
}
</style>

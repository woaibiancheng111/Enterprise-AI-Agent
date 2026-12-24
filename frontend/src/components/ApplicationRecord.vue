<template>
  <article class="record" :class="{ 'with-applicant': showEmployee }">
    <div v-if="showEmployee" class="applicant">
      <strong>{{ application.employeeName || application.employeeId }}</strong>
      <span>{{ application.department }} · {{ application.employeeId }}</span>
    </div>
    <div class="content">
      <strong>{{ applicationSummary(application) }}</strong>
      <p>{{ application.description }}</p>
      <div class="metadata">
        <span>{{ application.applyDate }} 提交</span>
        <span>单号 {{ application.applicationId }}</span>
        <span v-if="application.invoiceNumber">发票号 {{ application.invoiceNumber }}</span>
      </div>
      <div v-if="application.approval.steps.length" class="review">
        <div class="metadata">
          <span>审批流程 {{ application.approval.steps[0]?.version }}</span>
          <span>{{ application.approval.steps.map(step => roles[step.role]).join(' → ') }}</span>
        </div>
        <template v-for="step in application.approval.steps" :key="step.ordinal">
          <p v-if="step.decision">
            {{ roles[step.role] }} · {{ step.reviewerId }} · {{ step.decision === 'APPROVED' ? '通过' : '驳回' }}
            {{ step.reviewedAt?.replace('T', ' ').slice(0, 16) }}　{{ step.comment }}
          </p>
        </template>
      </div>
      <div v-else-if="application.reviewComment || application.reviewedAt" class="review">
        <p v-if="application.reviewComment">审批意见　{{ application.reviewComment }}</p>
        <div class="metadata">
          <span v-if="application.reviewerId">审批人 {{ application.reviewerId }}</span>
          <span v-if="application.reviewedAt">{{ application.reviewedAt.replace('T', ' ').slice(0, 16) }}</span>
        </div>
      </div>
    </div>
    <div class="actions">
      <span class="status" :class="application.status">{{ statusLabel }}</span>
      <slot />
    </div>
  </article>
</template>

<script setup lang="ts">
import { computed } from "vue";
import type { WorkflowApplication, WorkflowApplicationStatus } from "../types/enterprise";
import { applicationStatuses, applicationSummary } from "../utils/workflow";

const roles: Record<string, string> = {
  MANAGER: "主管", DIRECTOR: "总监", FINANCE: "财务", HR: "HR 考勤专员", HR_LEAD: "HR 负责人"
};
const props = defineProps<{ application: WorkflowApplication; showEmployee?: boolean }>();
const statusLabel = computed(() => {
  const status = props.application.status;
  const current = props.application.approval.steps.find(step => !step.decision);
  if (status === "PENDING" && current) return `待${roles[current.role]}审批`;
  return applicationStatuses[status as WorkflowApplicationStatus] || status;
});
</script>

<style scoped>
.record {
  display: grid;
  grid-template-columns: minmax(0, 1fr) auto;
  gap: 12px 24px;
  padding: 20px 0;
  border-top: 1px solid var(--line);
  color: var(--ink);
  line-height: 1.55;
  overflow-wrap: anywhere;
}

.record.with-applicant {
  grid-template-columns: minmax(108px, 18%) minmax(0, 1fr) auto;
}

.applicant, .content, .review {
  display: grid;
  align-content: start;
  gap: 5px;
}

.record strong { font-size: 15px; }
.record p { margin: 0; color: var(--ink-secondary); font-size: 14px; white-space: pre-wrap; }
.review { margin-top: 5px; padding-left: 12px; border-left: 3px solid var(--accent); }
.metadata, .applicant span { color: var(--muted); font-size: 13px; }
.metadata { display: flex; flex-wrap: wrap; gap: 3px 18px; }
.actions { display: flex; align-items: center; align-self: start; gap: 8px; }

.status {
  border-radius: 6px;
  padding: 3px 9px;
  font-size: 13px;
  font-weight: 600;
  color: var(--ink-secondary);
  background: var(--surface-soft);
}

.PENDING { color: var(--warning); background: var(--warning-soft); }
.APPROVED { color: var(--success); background: var(--success-soft); }
.REJECTED { color: var(--danger); background: var(--danger-soft); }

@container (max-width: 700px) {
  .record.with-applicant { grid-template-columns: minmax(0, 1fr) auto; }
  .with-applicant .applicant { grid-column: 1 / -1; display: flex; align-items: baseline; flex-wrap: wrap; gap: 8px; }
}

@container (max-width: 510px) {
  .record, .record.with-applicant { grid-template-columns: minmax(0, 1fr); }
  .actions { flex-wrap: wrap; }
  .status { margin-right: auto; }
}
</style>

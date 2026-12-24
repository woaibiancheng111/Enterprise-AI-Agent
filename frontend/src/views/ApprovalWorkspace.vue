<template>
  <div class="approvals" v-if="canReview">
    <header class="page-heading">
      <div>
        <h1>申请审批</h1>
        <p>处理请假和报销申请，按类型和审批状态查看记录。</p>
      </div>
    </header>
    <div class="status-filter" role="group" aria-label="按审批状态筛选">
      <button
        v-for="option in statusOptions"
        :key="option.value"
        type="button"
        :aria-pressed="status === option.value"
        @click="status = option.value"
      >
        <span>{{ option.label }}</span>
        <strong>{{ option.count }}</strong>
      </button>
    </div>
    <section class="inbox" :aria-busy="loading">
      <header class="filters">
        <label>
          <span>申请类型</span>
          <select v-model="type">
            <option value="all">全部</option>
            <option value="leave">请假</option>
            <option value="reimbursement">报销</option>
          </select>
        </label>
        <span class="count">共 {{ filtered.length }} 条</span>
        <button type="button" class="secondary-btn" :disabled="loading" @click="refresh">
          {{ loading ? '刷新中…' : '刷新' }}
        </button>
      </header>

      <p v-if="message" role="status" class="success">{{ message }}</p>
      <p v-if="error" role="alert" class="error">{{ error }}</p>
      <ApplicationRecord
        v-for="application in filtered"
        :key="`${application.type}-${application.applicationId}`"
        :application="application"
        show-employee
      >
        <template v-if="application.status === 'PENDING' && application.approval.canReview">
          <button type="button" class="secondary-btn" :disabled="loading" @click="openReview(application, 'REJECTED')">
            驳回
          </button>
          <button type="button" class="primary-btn" :disabled="loading" @click="openReview(application, 'APPROVED')">
            通过
          </button>
        </template>
      </ApplicationRecord>
      <p v-if="!filtered.length && !error" class="empty">
        {{ loading ? '正在加载申请…' : '暂无符合条件的申请' }}
      </p>
    </section>

    <dialog v-if="selected" ref="dialog" class="dialog review-dialog" aria-labelledby="review-title" @cancel.prevent="closeReview">
      <form @submit.prevent="submitReview">
        <header>
          <h2 id="review-title">{{ decision === 'APPROVED' ? '通过申请' : '驳回申请' }}</h2>
          <p>{{ selected.employeeName }} · {{ selected.employeeId }} · {{ selected.applicationId }}</p>
        </header>
        <div class="details">
          <strong>{{ applicationSummary(selected) }}</strong>
          <p>{{ selected.description }}</p>
          <p v-if="selected.invoiceNumber">发票号 {{ selected.invoiceNumber }}</p>
        </div>
        <label class="field">
          <span>审批意见</span>
          <textarea v-model.trim="comment" rows="3" :disabled="submitting" maxlength="512" required></textarea>
        </label>
        <p v-if="reviewError" role="alert" class="error">{{ reviewError }}</p>
        <footer class="dialog-actions">
          <button type="button" class="secondary-btn" :disabled="submitting" @click="closeReview">取消</button>
          <button type="submit" :class="decision === 'APPROVED' ? 'primary-btn' : 'danger-btn'"
            :disabled="submitting || !comment">
            {{ submitting ? '提交中…' : decision === 'APPROVED' ? '确认通过' : '确认驳回' }}
          </button>
        </footer>
      </form>
    </dialog>
  </div>
</template>

<script setup lang="ts">
import { computed, nextTick, onMounted, ref } from "vue";
import { isAxiosError } from "axios";
import ApplicationRecord from "../components/ApplicationRecord.vue";
import {
  extractErrorMessage,
  listWorkflowApplications,
  reviewLeaveApplication,
  reviewReimbursementApplication
} from "../services/enterpriseApi";
import type {
  ReviewRequest,
  UserProfile,
  WorkflowApplication,
  WorkflowApplicationStatus,
  WorkflowApplicationType
} from "../types/enterprise";
import { applicationStatuses, applicationSummary } from "../utils/workflow";

const props = defineProps<{ user: UserProfile }>();
const canReview = computed(() => props.user.permissions.includes("WORKFLOW_MANAGE"));
const applications = ref<WorkflowApplication[]>([]);
const type = ref<WorkflowApplicationType | "all">("all");
const status = ref<WorkflowApplicationStatus | "all">("PENDING");
const loading = ref(false);
const message = ref("");
const error = ref("");
const dialog = ref<HTMLDialogElement | null>(null);
const selected = ref<WorkflowApplication | null>(null);
const decision = ref<ReviewRequest["decision"]>("APPROVED");
const comment = ref("");
const submitting = ref(false);
const reviewError = ref("");

const matchingType = computed(() => type.value === "all"
  ? applications.value
  : applications.value.filter(item => item.type === type.value)
);
const filtered = computed(() => status.value === "all"
  ? matchingType.value
  : matchingType.value.filter(item => item.status === status.value)
);
const statusOptions = computed(() => {
  const items = matchingType.value;
  const codes = Object.keys(applicationStatuses) as WorkflowApplicationStatus[];
  return [
    ...codes.map(value => ({
      value,
      label: applicationStatuses[value],
      count: items.filter(item => item.status === value).length
    })),
    { value: "all" as const, label: "全部申请", count: items.length }
  ];
});

onMounted(refresh);

async function refresh() {
  if (loading.value || !canReview.value) return;
  loading.value = true;
  message.value = "";
  error.value = "";
  try {
    const result = await listWorkflowApplications("all", "all");
    applications.value = result.applications;
  } catch (err) {
    error.value = `加载审批列表失败，${extractErrorMessage(err)}`;
  } finally {
    loading.value = false;
  }
}

async function openReview(application: WorkflowApplication, choice: ReviewRequest["decision"]) {
  selected.value = application;
  decision.value = choice;
  comment.value = choice === "APPROVED" ? "审批通过" : "";
  reviewError.value = "";
  await nextTick();
  dialog.value?.showModal();
}

function closeReview() {
  if (submitting.value) return;
  dialog.value?.close();
  selected.value = null;
}

async function submitReview() {
  const application = selected.value;
  if (!application || !comment.value || submitting.value) return;
  submitting.value = true;
  reviewError.value = "";
  try {
    const review = application.type === "leave" ? reviewLeaveApplication : reviewReimbursementApplication;
    const result = await review(application.applicationId, { decision: decision.value, comment: comment.value });
    if (!result.success) {
      reviewError.value = result.message;
      return;
    }
    dialog.value?.close();
    selected.value = null;
    applications.value = applications.value.map(item => item === application ? result.application : item);
    await refresh();
    message.value = result.message;
  } catch (err) {
    if (isAxiosError(err) && err.response?.status === 409) {
      dialog.value?.close();
      selected.value = null;
      await refresh();
      error.value = [extractErrorMessage(err), error.value].filter(Boolean).join("，");
    } else {
      reviewError.value = extractErrorMessage(err);
    }
  } finally {
    submitting.value = false;
  }
}
</script>

<style scoped>
.approvals { container-type: inline-size; color: var(--ink); }
.status-filter { display: grid; grid-template-columns: repeat(4, 1fr); gap: 14px; margin-bottom: 18px; }
.status-filter button, .inbox { border: 1px solid var(--line); border-radius: 14px; background: var(--surface); }
.status-filter button {
  display: flex;
  align-items: center;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 10px;
  padding: 18px 22px;
  font-size: 14px;
  color: var(--ink-secondary);
  cursor: pointer;
}

.status-filter strong { color: var(--ink); font-size: 25px; font-variant-numeric: tabular-nums; }
.status-filter button:hover { border-color: var(--accent); }
.status-filter button[aria-pressed="true"] {
  color: var(--primary);
  background: var(--accent-soft);
  border-color: var(--primary);
  box-shadow: var(--shadow-sm);
  transform: translateY(-1px);
  transition: transform var(--duration-fast) var(--ease-out), box-shadow var(--duration-fast) var(--ease-out);
}
.status-filter button[aria-pressed="true"] strong { color: inherit; }
.inbox { container-type: inline-size; padding: 0 22px; }
.filters, .filters label { display: flex; flex-wrap: wrap; align-items: center; gap: 12px; font-size: 14px; }
.filters { padding: 18px 0; }
.filters select { width: auto; min-width: 106px; padding: 8px 10px; border: 1px solid var(--line-strong); border-radius: 8px; }
.filters button { margin-left: auto; }
.count, .empty, .review-dialog header p { color: var(--muted); font-size: 14px; }
.empty { margin: 0; border-top: 1px solid var(--line); padding: 48px 0; text-align: center; }
.inbox > .success, .inbox > .error { margin: 0 0 16px; }
.review-dialog {
  margin: auto;
  padding: 24px;
  border-radius: 14px;
  width: min(520px, calc(100% - 32px));
  border: 0;
  color: var(--ink);
  max-height: calc(100dvh - 32px);
  overflow: auto;
  overflow-wrap: anywhere;
}

.review-dialog::backdrop { background: rgb(20 36 32 / 42%); }
.review-dialog form { display: grid; gap: 16px; min-width: 0; }
.dialog-actions { display: flex; justify-content: flex-end; gap: 8px; padding-top: 6px; }
.review-dialog h2 { margin: 0; font-size: 20px; }
.review-dialog p { margin: 6px 0 0; font-size: 14px; }
.review-dialog .field textarea { width: 100%; padding: 10px 12px; border: 1px solid var(--line-strong); border-radius: 8px; color: var(--ink); background: var(--surface); }
.review-dialog .field textarea:focus { border-color: var(--primary); outline: 2px solid rgb(42 92 72 / 14%); }
.details { padding: 14px; background: var(--surface-soft); border-radius: 8px; line-height: 1.6; }
.details p { white-space: pre-wrap; }

@container (max-width: 680px) {
  .status-filter { grid-template-columns: repeat(2, 1fr); gap: 10px; margin-bottom: 14px; }
  .status-filter button { padding: 12px; }
  .status-filter strong { font-size: 21px; }
  .inbox { padding: 0 16px; }
}

@container (max-width: 370px) {
  .filters { gap: 8px; }
  .count { order: 3; flex-basis: 100%; }
}
</style>

<template>
  <section class="ticket-card">
    <div class="ticket-card-head">
      <div><small>{{ ticket.requirementType }} · {{ ticket.ticketId }}</small><h3>{{ ticket.title }}</h3></div>
      <span :class="['ticket-state', ticketStateClass(ticket.status)]">{{ ticketStatusLabel(ticket.status) }}</span>
    </div>
    <p>{{ ticket.description }}</p>
    <dl>
      <div><dt>受理组</dt><dd>{{ ticket.assigneeGroup }}</dd></div>
      <div><dt>优先级</dt><dd>{{ ticket.priority }}</dd></div>
      <div><dt>申请人</dt><dd>{{ ticket.employeeName }}（{{ ticket.employeeId || '未关联' }}）</dd></div>
      <div><dt>响应时限</dt><dd>{{ ticket.sla }}</dd></div>
    </dl>
    <details v-if="ticket.actionItems.length" class="action-items">
      <summary>受理后处理步骤</summary>
      <ol><li v-for="(item, index) in ticket.actionItems" :key="index">{{ item }}</li></ol>
    </details>
    <div v-if="ticket.missingFields.length" class="ticket-followup">
      <span>还需补充 {{ ticket.missingFields.join('、') }}</span>
      <button class="secondary-btn" type="button" @click="openTicketDetails">补充信息</button>
    </div>
    <div v-else-if="ticket.status === 'READY_TO_SUBMIT'" class="ticket-followup">
      <button v-if="ticketFields.length" class="secondary-btn" type="button" :disabled="submitting" @click="openTicketDetails">修改信息</button>
      <span v-else>请核对信息后提交</span>
      <button class="primary-btn" type="button" :disabled="submitting" @click="submitTicket">
        {{ submitting ? '提交中…' : '提交服务请求' }}
      </button>
    </div>
    <p v-if="feedback" :class="['ticket-feedback', feedback.type]" role="status">{{ feedback.text }}</p>
  </section>

  <dialog ref="ticketDialog" class="dialog ticket-dialog" aria-label="补充服务请求">
    <form @submit.prevent="submitTicketDetails">
      <header><h2>补充服务请求</h2><p>{{ ticket.title }}</p></header>
      <label v-for="field in ticketFields" :key="field" class="field">
        <span>{{ field }}</span>
        <textarea v-if="isLongField(field)" v-model.trim="ticketValues[field]" rows="3" :placeholder="`请输入${field}`" required></textarea>
        <input v-else v-model.trim="ticketValues[field]" :type="ticketInputType(field)" :placeholder="`请输入${field}`" required />
      </label>
      <p v-if="ticketFormError" class="error" role="alert">{{ ticketFormError }}</p>
      <footer class="dialog-actions">
        <button class="secondary-btn" type="button" @click="ticketDialog?.close()">取消</button>
        <button class="primary-btn" type="submit">保存并核对</button>
      </footer>
    </form>
  </dialog>
</template>

<script setup lang="ts">
import { ref } from "vue";
import { extractErrorMessage, submitServiceTicket } from "../services/enterpriseApi";
import type { ServiceTicketDraft } from "../types/enterprise";

const props = defineProps<{ draft: ServiceTicketDraft }>();
const emit = defineEmits<{ submitting: [value: boolean]; submitted: [] }>();
const ticket = ref(props.draft);
const submitting = ref(false);
const feedback = ref<{ type: "success" | "error"; text: string }>();
const ticketDialog = ref<HTMLDialogElement | null>(null);
const ticketFields = [...new Set(props.draft.missingFields)];
let savedValues = Object.fromEntries(ticketFields.map(field => [field, defaultTicketValue(props.draft, field)]));
const ticketValues = ref<Record<string, string>>({});
const ticketFormError = ref("");

function openTicketDetails(): void {
  ticketValues.value = { ...savedValues };
  ticketFormError.value = "";
  ticketDialog.value?.showModal();
}

function defaultTicketValue(ticket: ServiceTicketDraft, field: string): string {
  const key = field.replace(/\s/g, "");
  if (key.includes("申请人姓名") || key.includes("员工姓名")) return ticket.employeeName;
  if (key.includes("员工工号") || key.includes("员工编号") || key.includes("申请人工号")) return ticket.employeeId || "";
  if (key.includes("所属部门") || key.includes("部门")) return ticket.department === "待服务台确认" ? "" : ticket.department;
  return "";
}

function submitTicketDetails(): void {
  const missing = ticketFields.find(field => !ticketValues.value[field]?.trim());
  if (missing) {
    ticketFormError.value = `请补充${missing}。`;
    return;
  }
  savedValues = { ...ticketValues.value };
  const supplement = ticketFields.map(field => `${field}：${savedValues[field]}`).join("\n");
  ticket.value = {
    ...props.draft,
    description: `${props.draft.description}\n${supplement}`,
    missingFields: [],
    status: "READY_TO_SUBMIT"
  };
  feedback.value = undefined;
  ticketDialog.value?.close();
}

async function submitTicket(): Promise<void> {
  if (ticket.value.status !== "READY_TO_SUBMIT" || ticket.value.missingFields.length || submitting.value) return;
  submitting.value = true;
  emit("submitting", true);
  feedback.value = undefined;
  try {
    const result = await submitServiceTicket(ticket.value);
    if (!result.success) throw new Error(result.message);
    ticket.value = result.ticket;
    emit("submitted");
    feedback.value = { type: "success", text: result.message };
  } catch (error) {
    feedback.value = { type: "error", text: extractErrorMessage(error) };
  } finally {
    submitting.value = false;
    emit("submitting", false);
  }
}

function ticketStatusLabel(status: string): string {
  if (status === "NEED_MORE_INFO") return "待补充";
  if (status === "READY_TO_SUBMIT") return "待确认";
  if (status === "SUBMITTED") return "已提交";
  return status;
}

function ticketStateClass(status: string): string {
  if (status === "SUBMITTED") return "state-submitted";
  if (status === "READY_TO_SUBMIT") return "state-ready";
  return "state-missing";
}

function isLongField(field: string): boolean {
  return /(说明|原因|描述|用途|备注|详情|需求|材料|背景)/.test(field);
}

function ticketInputType(field: string): "date" | "text" {
  return /(日期|时间)/.test(field) ? "date" : "text";
}

</script>

<style scoped>
.ticket-card { margin-top: 14px; padding: 18px; border: 1px solid var(--line-strong); border-radius: 10px; background: var(--surface); overflow-wrap: anywhere; }
.action-items { margin-top: 14px; color: var(--ink-secondary); font-size: 12px; line-height: 1.8; }
.action-items summary { color: var(--primary); cursor: pointer; }
.ticket-card-head { display: flex; align-items: flex-start; justify-content: space-between; gap: 11px; }
.ticket-card-head small { display: block; color: var(--muted); font-size: 11px; }
.ticket-card h3 { margin: 5px 0 0; color: var(--ink); font-size: 14px; font-weight: 640; }
.ticket-state { flex: 0 0 auto; padding: 4px 8px; border-radius: 20px; font-size: 11px; }
.state-missing { color: var(--warning); background: var(--warning-soft); }
.state-ready { color: var(--primary); background: var(--accent-soft); }
.state-submitted { color: var(--success); background: var(--success-soft); }
.ticket-card > p { margin: 9px 0 0; color: var(--muted); font-size: 12px; line-height: 1.65; white-space: pre-wrap; }
.ticket-card dl { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 8px 16px; margin: 14px 0 0; padding-top: 12px; border-top: 1px solid var(--line); }
.ticket-card dl div { min-width: 0; }
.ticket-card dt { color: var(--muted); font-size: 10px; }
.ticket-card dd { margin: 4px 0 0; color: var(--ink-secondary); font-size: 11px; overflow-wrap: anywhere; }
.ticket-followup { display: flex; align-items: center; justify-content: space-between; gap: 10px; margin-top: 14px; padding-top: 12px; border-top: 1px solid var(--line); }
.ticket-followup > span { color: var(--muted); font-size: 11px; line-height: 1.5; }
.ticket-feedback { margin-top: 10px; font-size: 12px; }
.ticket-feedback.success { color: var(--success); }
.ticket-feedback.error { color: var(--danger); }
.ticket-dialog { width: min(520px, calc(100% - 32px)); max-height: calc(100dvh - 32px); padding: 24px; border: 0; border-radius: 14px; overflow: auto; color: var(--ink); }
.ticket-dialog::backdrop { background: rgb(20 36 32 / 42%); }
.ticket-dialog form { display: grid; gap: 15px; }
.ticket-dialog h2 { margin: 0 0 5px; font-size: 19px; font-weight: 650; }
.ticket-dialog header p { margin: 0; color: var(--muted); font-size: 13px; }
.ticket-dialog .field input, .ticket-dialog .field textarea { min-width: 0; padding: 10px 12px; border: 1px solid var(--line-strong); border-radius: 8px; }
.ticket-dialog .field textarea { resize: vertical; }
.dialog-actions { display: flex; justify-content: flex-end; gap: 8px; padding-top: 6px; }

@media (max-width: 620px) {
  .ticket-card dl { grid-template-columns: minmax(0, 1fr); }
  .ticket-followup { flex-wrap: wrap; }
}
</style>

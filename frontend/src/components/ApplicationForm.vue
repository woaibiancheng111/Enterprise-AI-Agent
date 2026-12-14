<template>
  <dialog ref="dialog" class="dialog application-form" aria-labelledby="application-title" @cancel.prevent="close">
    <form @submit.prevent="submit">
      <header>
        <h2 id="application-title">{{ isLeave ? '请假申请' : '报销申请' }}</h2>
        <p>{{ employee.name }} · {{ employee.employeeId }} · {{ employee.department }}</p>
      </header>
      <fieldset :disabled="submitting">
        <template v-if="isLeave">
          <label class="field">
            <span>请假类型</span>
            <select v-model="leave.leaveType" name="leaveType">
              <option v-for="(label, code) in leaveTypes" :key="code" :value="code">{{ label }}</option>
            </select>
          </label>
          <div class="dates">
            <label class="field">
              <span>开始日期</span>
              <input v-model="leave.startDate" name="startDate" type="date" required />
            </label>
            <label class="field">
              <span>结束日期</span>
              <input v-model="leave.endDate" name="endDate" type="date" :min="leave.startDate" required />
            </label>
          </div>
          <label class="field">
            <span>请假原因</span>
            <textarea v-model.trim="leave.reason" name="reason" rows="3" required maxlength="512"></textarea>
          </label>
          <label v-if="canApprove" class="auto-approve">
            <input v-model="leave.autoApprove" type="checkbox" />
            提交后自动审批通过
          </label>
        </template>

        <template v-else>
          <label class="field">
            <span>报销类型</span>
            <select v-model="expenseType" name="type">
              <option v-for="(label, code) in reimbursementTypes" :key="code" :value="code">{{ label }}</option>
            </select>
          </label>
          <label class="field">
            <span>报销金额（元）</span>
            <input v-model.number="amount" name="amount" type="number" inputmode="decimal"
              placeholder="0.00" min="0.01" max="9999999999.99" step="0.01" required />
          </label>
          <label class="field">
            <span>费用说明</span>
            <textarea v-model.trim="description" name="description" rows="3" required maxlength="512"></textarea>
          </label>
          <label class="field">
            <span>发票号码（选填）</span>
            <input v-model.trim="invoiceNumber" name="invoiceNumber" maxlength="128" />
          </label>
        </template>
      </fieldset>

      <p v-if="error" role="alert" class="error">{{ error }}</p>
      <footer class="dialog-actions">
        <button type="button" class="secondary-btn" :disabled="submitting" @click="close">取消</button>
        <button type="submit" class="primary-btn" :disabled="submitting">
          {{ submitting ? '提交中…' : isLeave && leave.autoApprove ? '提交并通过' : '提交申请' }}
        </button>
      </footer>
    </form>
  </dialog>
</template>

<script setup lang="ts">
import { computed, onMounted, reactive, ref } from "vue";
import { extractErrorMessage, submitLeaveApplication, submitReimbursement } from "../services/enterpriseApi";
import type {
  EmployeeCard,
  SubmitLeaveRequest,
  SubmitReimbursementRequest,
  WorkflowApplicationType
} from "../types/enterprise";
import { leaveTypes, reimbursementTypes } from "../utils/workflow";

const props = defineProps<{ employee: EmployeeCard; type: WorkflowApplicationType; canApprove: boolean }>();
const emit = defineEmits<{ close: []; submitted: [message: string] }>();
const dialog = ref<HTMLDialogElement | null>(null);
const submitting = ref(false);
const error = ref("");
const isLeave = computed(() => props.type === "leave");
const leave = reactive<SubmitLeaveRequest>({
  employeeId: props.employee.employeeId,
  leaveType: "ANNUAL",
  startDate: "",
  endDate: "",
  reason: "",
  autoApprove: false
});
const expenseType = ref<SubmitReimbursementRequest["type"]>("TRAVEL");
const amount = ref<number | "">("");
const description = ref("");
const invoiceNumber = ref("");

onMounted(() => dialog.value?.showModal());

function close() {
  if (submitting.value) return;
  dialog.value?.close();
  emit("close");
}

async function submit() {
  if (submitting.value) return;
  if (isLeave.value && leave.startDate > leave.endDate) {
    error.value = "结束日期不能早于开始日期。";
    return;
  }
  if (!(isLeave.value ? leave.reason : description.value)) {
    error.value = isLeave.value ? "请填写请假原因。" : "请填写费用说明。";
    return;
  }
  submitting.value = true;
  error.value = "";
  try {
    const result = isLeave.value
      ? await submitLeaveApplication({ ...leave })
      : await submitReimbursement({
          employeeId: props.employee.employeeId,
          type: expenseType.value,
          amount: Number(amount.value),
          description: description.value,
          invoiceNumber: invoiceNumber.value || undefined
        });
    if (!result.success) {
      error.value = result.message;
      return;
    }
    dialog.value?.close();
    emit("submitted", result.message);
  } catch (err) {
    error.value = extractErrorMessage(err);
  } finally {
    submitting.value = false;
  }
}
</script>

<style scoped>
.application-form {
  margin: auto;
  padding: 24px;
  border-radius: 14px;
  border: 0;
  color: #1c3049;
  width: min(520px, calc(100% - 32px));
  max-height: calc(100dvh - 32px);
  overflow: auto;
}

.application-form::backdrop { background: rgb(20 36 64 / 42%); }
.application-form h2 { margin: 0 0 6px; font-size: 20px; }
.application-form p { margin: 0; font-size: 14px; overflow-wrap: anywhere; }
.application-form header p { color: #65758c; }
.dialog-actions { display: flex; justify-content: flex-end; gap: 8px; padding-top: 6px; }
form, fieldset { display: grid; gap: 16px; min-width: 0; }
fieldset { margin: 0; padding: 0; border: 0; }
.dates { display: grid; grid-template-columns: repeat(auto-fit, minmax(min(160px, 100%), 1fr)); gap: 12px; }
.field, input { min-width: 0; }
.field input, .field select, .field textarea {
  width: 100%;
  padding: 10px 12px;
  border: 1px solid #cad5e3;
  border-radius: 8px;
  color: #1c3049;
  background: #fff;
}
.field input:focus, .field select:focus, .field textarea:focus { border-color: #235bd6; outline: 2px solid rgb(35 91 214 / 14%); }
.auto-approve { display: flex; gap: 8px; align-items: center; font-size: 14px; }
.auto-approve input { width: 16px; height: 16px; margin: 0; accent-color: #235bd6; }
</style>

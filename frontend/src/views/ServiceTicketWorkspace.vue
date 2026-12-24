<template>
  <section class="ticket-workspace">
    <header class="page-heading">
      <div>
        <h1>服务工单</h1>
        <p>描述遇到的问题，核对草稿、补齐信息后提交给服务台。</p>
      </div>
      <button v-if="draft" type="button" class="secondary-btn" :disabled="submitting" @click="reset">
        {{ submitted ? '新建工单' : '清空草稿' }}
      </button>
    </header>
    <form v-if="!submitted" class="surface" @submit.prevent="createDraft">
      <label class="field">
        <span>诉求描述</span>
        <textarea
          v-model="message" rows="5" maxlength="2000" required :disabled="loading || submitting" :readonly="!!draft"
          placeholder="例如，办公键盘失灵，希望本周内更换一台。"
          @keydown.ctrl.enter.prevent="createDraft"
        ></textarea>
      </label>
      <footer>
        <span>{{ message.length }} / 2000</span>
        <button v-if="draft" class="secondary-btn" type="button" :disabled="submitting" @click="draft = null">修改诉求</button>
        <button v-else class="primary-btn" type="submit" :disabled="loading || !message.trim()">
          {{ loading ? '正在整理…' : '生成工单草稿' }}
        </button>
      </footer>
    </form>
    <p v-if="error" class="error" role="alert">{{ error }}</p>
    <ServiceTicketCard v-if="draft" :draft="draft" @submitting="submitting = $event" @submitted="submitted = true" />
    <TicketInbox :desk="user.role === 'HR'" :submitted="submitted" />
  </section>
</template>

<script setup lang="ts">
import { ref } from "vue";
import TicketInbox from "../components/TicketInbox.vue";
import ServiceTicketCard from "../components/ServiceTicketCard.vue";
import { draftServiceTicket, extractErrorMessage } from "../services/enterpriseApi";
import type { ServiceTicketDraft, UserProfile } from "../types/enterprise";

defineProps<{ user: UserProfile }>();
const message = ref("");
const draft = ref<ServiceTicketDraft | null>(null);
const loading = ref(false);
const submitting = ref(false);
const submitted = ref(false);
const error = ref("");

async function createDraft() {
  if (!message.value.trim() || loading.value || draft.value) return;
  loading.value = true;
  error.value = "";
  try {
    draft.value = await draftServiceTicket(message.value.trim());
  } catch (cause) {
    error.value = extractErrorMessage(cause);
  } finally {
    loading.value = false;
  }
}

function reset() {
  message.value = "";
  draft.value = null;
  submitted.value = false;
  error.value = "";
}
</script>

<style scoped>
.ticket-workspace { max-width: 860px; }
.page-heading { flex-wrap: wrap; }
.surface { padding: 18px; }
textarea { width: 100%; resize: vertical; padding: 12px; border: 1px solid var(--line-strong); border-radius: 8px; font-weight: 400; line-height: 1.75; }
textarea:read-only { color: var(--muted); background: var(--surface-soft); }
footer { display: flex; align-items: center; justify-content: space-between; margin-top: 12px; color: var(--muted); font-size: 12px; }
</style>

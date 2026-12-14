<template>
  <section class="assistant-workspace">
    <header class="page-heading assistant-heading">
      <div>
        <h1>{{ policy ? '制度查询' : 'AI 助手' }}</h1>
        <p>{{ policy ? '查阅企业制度、办理条件和所需材料。' : '咨询企业制度，查询申请进度，或把诉求整理成工单。' }}</p>
      </div>
    </header>

    <div class="assistant-layout">
      <section class="conversation surface" aria-label="AI 助手对话">
        <div class="conversation-topline">
          <nav class="chat-modes" aria-label="助手功能">
            <RouterLink :to="{ name: 'assistant' }"><MessageSquareText :size="16" aria-hidden="true" />综合办理</RouterLink>
            <RouterLink :to="{ name: 'policy' }"><BookOpenText :size="16" aria-hidden="true" />查制度</RouterLink>
          </nav>
          <button class="quiet-button" type="button" :disabled="pending" @click="startNewConversation">
            <RotateCcw :size="15" aria-hidden="true" /> 新对话
          </button>
        </div>

        <div class="conversation-scroll" ref="conversationElement" aria-live="polite">
          <div v-if="!messages.length" class="welcome-state">
            <span class="welcome-mark"><Sparkles :size="20" :stroke-width="1.7" aria-hidden="true" /></span>
            <h2>{{ policy ? '想查哪项制度？' : `你好，${user.displayName}` }}</h2>
            <div class="suggestion-list" aria-label="常见问题">
              <button v-for="item in suggestions" :key="item.title" type="button" @click="sendMessage(item.question)">
                <component :is="item.icon" :size="17" aria-hidden="true" />
                <span><strong>{{ item.title }}</strong><small>{{ item.hint }}</small></span>
                <ArrowUpRight :size="15" aria-hidden="true" />
              </button>
            </div>
          </div>

          <article v-for="message in messages" :key="message.id" :class="['message-row', message.role]">
            <span v-if="message.role === 'assistant'" class="message-avatar"><Bot :size="16" aria-hidden="true" /></span>
            <div class="message-content">
              <p v-if="message.role === 'user'" class="user-message">{{ message.text }}</p>
              <template v-else>
                <ServiceTicketCard v-if="message.teamResponse?.ticket" :draft="message.teamResponse.ticket" />
                <div v-else-if="message.text" class="answer-body" v-html="renderMarkdown(message.text)"></div>
                <span v-else-if="pending" class="pending-row" role="status">
                  <LoaderCircle :size="15" class="spinner" aria-hidden="true" /> 正在处理你的问题…
                </span>

                <details v-if="message.references || message.teamResponse?.steps?.length" class="evidence-panel">
                  <summary>{{ message.teamResponse ? '查看依据与处理过程' : '查看参考来源' }}</summary>
                  <div v-if="message.teamResponse?.citations?.length" class="evidence-section">
                    <h3>参考制度</h3>
                    <ul>
                      <li v-for="(citation, citationIndex) in message.teamResponse.citations" :key="`${citation.sourceFile}-${citationIndex}`">
                        <strong>{{ citation.sourceFile }}</strong>
                        <span>{{ citation.highlight }}</span>
                      </li>
                    </ul>
                  </div>
                  <p v-else-if="message.references" class="references">{{ message.references }}</p>
                  <ol v-if="message.teamResponse?.steps?.length" class="actual-steps">
                    <li v-for="(step, stepIndex) in message.teamResponse.steps" :key="`${step.code}-${stepIndex}`">
                      <Check v-if="step.status === 'done'" :size="14" aria-hidden="true" />
                      <Clock3 v-else :size="14" aria-hidden="true" />
                      <span>{{ step.summary }}<small v-if="step.output && step.code !== 'tool'">{{ step.output }}</small></span>
                    </li>
                  </ol>
                </details>
                <p v-if="message.error" class="inline-error" role="alert">{{ message.error }}</p>
              </template>
            </div>
          </article>

        </div>

        <form class="composer" @submit.prevent="sendMessage()">
          <label class="sr-only" for="assistant-message">输入问题</label>
          <textarea id="assistant-message" v-model="draft" rows="2" :disabled="pending" :placeholder="policy ? '输入想了解的制度问题…' : '输入问题或描述你要办理的事项…'" @keydown.enter.exact="onEnter"></textarea>
          <div class="composer-footer">
            <span>{{ policy ? '仅查询制度和参考来源' : '信息完整的请假、报销指令会直接提交申请。' }}</span>
            <button class="primary-btn send-button" type="submit" :disabled="pending || !draft.trim()">
              {{ pending ? '处理中…' : '发送' }}<Send :size="15" aria-hidden="true" />
            </button>
          </div>
        </form>
      </section>

      <aside class="service-rail">
        <section class="rail-section direct-actions">
          <div class="rail-heading"><h2>直接办理</h2></div>
          <RouterLink :to="{ name: 'people', query: { action: 'leave' } }" class="action-link">
            <span class="action-icon leave-icon"><CalendarPlus :size="17" aria-hidden="true" /></span>
            <span><strong>{{ onBehalf ? '代办请假' : '申请请假' }}</strong><small>{{ onBehalf ? '选择员工后填写日期与原因' : '填写日期和请假原因' }}</small></span>
            <ChevronRight :size="16" aria-hidden="true" />
          </RouterLink>
          <RouterLink :to="{ name: 'people', query: { action: 'reimbursement' } }" class="action-link">
            <span class="action-icon expense-icon"><ReceiptText :size="17" aria-hidden="true" /></span>
            <span><strong>{{ onBehalf ? '代办报销' : '申请报销' }}</strong><small>{{ onBehalf ? '选择员工后填写报销信息' : '填写金额、类型与说明' }}</small></span>
            <ChevronRight :size="16" aria-hidden="true" />
          </RouterLink>
          <RouterLink :to="{ name: 'people' }" class="action-link">
            <span class="action-icon records-icon"><ClipboardList :size="17" aria-hidden="true" /></span>
            <span><strong>{{ onBehalf ? '员工申请记录' : '我的申请记录' }}</strong><small>查看申请状态与余额</small></span>
            <ChevronRight :size="16" aria-hidden="true" />
          </RouterLink>
        </section>

      </aside>
    </div>
  </section>
</template>

<script setup lang="ts">
import DOMPurify from "dompurify";
import { marked } from "marked";
import { computed, nextTick, onBeforeUnmount, reactive, ref } from "vue";
import { RouterLink } from "vue-router";
import {
  ArrowUpRight,
  Bot,
  BookOpenText,
  CalendarDays,
  CalendarPlus,
  Check,
  ChevronRight,
  ClipboardList,
  Clock3,
  Headset,
  LoaderCircle,
  MessageSquareText,
  ReceiptText,
  RotateCcw,
  Send,
  Sparkles
} from "@lucide/vue";
import ServiceTicketCard from "../components/ServiceTicketCard.vue";
import { extractErrorMessage, requestDigitalTeam, streamPolicyAnswer } from "../services/enterpriseApi";
import type { ChatMessage, UserProfile } from "../types/enterprise";

const props = defineProps<{ user: UserProfile; policy?: boolean }>();
const onBehalf = computed(() => !props.user.employeeId && ["HR", "ADMIN"].includes(props.user.role));
const leavePolicy = { title: "查找请假制度", hint: "审批流程与材料要求", question: "请按公司制度说明请假审批流程", icon: BookOpenText };
const expenses = { title: "报销规定", hint: "差旅费用与凭证", question: "差旅报销需要哪些材料？", icon: ReceiptText };
const suggestions = computed(() => props.policy ? [
  leavePolicy,
  expenses,
  { title: "考勤制度", hint: "打卡与补签流程", question: "忘记打卡如何补签？", icon: CalendarDays }
] : [
  leavePolicy,
  props.user.employeeId ? { title: "查询假期余额", hint: "查看当前可用天数", question: "查一下我的假期余额", icon: CalendarDays } : expenses,
  { title: "整理服务请求", hint: "申领办公用品", question: "请帮我整理一个办公用品申领服务工单", icon: Headset }
]);
const messages = ref<ChatMessage[]>([]);
const draft = ref("");
const pending = ref(false);
const conversationElement = ref<HTMLElement | null>(null);
const controller = new AbortController();
let chatId = createClientId();

onBeforeUnmount(() => controller.abort());

function createClientId(): string {
  return crypto.randomUUID?.() ?? `web-${Date.now()}-${Math.random().toString(16).slice(2)}`;
}

function onEnter(event: KeyboardEvent): void {
  if (event.isComposing) return;
  event.preventDefault();
  void sendMessage();
}

async function sendMessage(preset?: string): Promise<void> {
  const query = (preset || draft.value).trim();
  if (!query || pending.value) return;
  if (!preset) draft.value = "";
  const reply = reactive<ChatMessage>({ id: createClientId(), role: "assistant", text: "" });
  messages.value.push({ id: createClientId(), role: "user", text: query }, reply);
  pending.value = true;
  await scrollToBottom();
  try {
    if (props.policy) {
      await streamPolicyAnswer(query, chatId, chunk => {
        reply.text += chunk;
        void scrollToBottom();
      }, controller.signal);
    } else {
      reply.teamResponse = await requestDigitalTeam(query, chatId);
      reply.text = reply.teamResponse.answer ?? "";
    }
    const marker = "\n\n---\n【参考来源】\n";
    const split = reply.text.lastIndexOf(marker);
    if (split >= 0) {
      reply.references = reply.text.slice(split + marker.length).trim();
      reply.text = reply.text.slice(0, split);
    }
    if (!reply.text.trim() && !reply.teamResponse?.ticket) reply.text = "暂时无法生成答复，请稍后再试。";
  } catch (error) {
    reply.error = extractErrorMessage(error);
  } finally {
    pending.value = false;
    await scrollToBottom();
  }
}

function startNewConversation(): void {
  if (pending.value) return;
  messages.value = [];
  chatId = createClientId();
  draft.value = "";
}

function renderMarkdown(markdown: string): string {
  if (!markdown) return "";
  return DOMPurify.sanitize(marked.parse(markdown) as string);
}

async function scrollToBottom(): Promise<void> {
  await nextTick();
  const panel = conversationElement.value;
  if (panel) panel.scrollTop = panel.scrollHeight;
}
</script>

<style scoped>
.assistant-workspace { min-width: 0; color: var(--ink); }
.assistant-heading { align-items: center; margin-bottom: 17px; }
.assistant-layout { display: grid; grid-template-columns: minmax(0, 1fr) 254px; gap: 18px; align-items: start; }
.conversation { display: grid; grid-template-rows: 58px minmax(230px, 1fr) auto; min-width: 0; height: min(760px, calc(100dvh - 190px)); min-height: 460px; overflow: hidden; }
.conversation-topline { display: flex; align-items: center; justify-content: space-between; padding: 0 19px; border-bottom: 1px solid #ebeff4; }
.chat-modes { display: flex; gap: 5px; }
.chat-modes a { display: flex; align-items: center; gap: 6px; padding: 8px 11px; border-radius: 7px; color: #51637a; text-decoration: none; font-size: 13px; }
.chat-modes a:hover { background: #f5f7fa; }
.chat-modes a.router-link-exact-active { color: #235bd6; background: #edf3ff; font-weight: 600; }
.quiet-button { display: inline-flex; align-items: center; gap: 6px; padding: 7px 9px; border: 0; border-radius: 7px; color: #718097; background: transparent; font-size: 12px; cursor: pointer; }
.quiet-button:hover:not(:disabled) { color: var(--blue); background: #f1f5fd; }
.quiet-button:disabled { opacity: .5; cursor: wait; }
.conversation-scroll { min-height: 0; overflow: auto; padding: 25px clamp(17px, 3vw, 38px); scroll-behavior: smooth; }
.welcome-state { max-width: 630px; margin: 12px auto 0; }
.welcome-mark { display: grid; width: 40px; height: 40px; place-items: center; border: 1px solid #dce6fa; border-radius: 11px; color: #2b5fbd; background: #f1f5ff; }
.welcome-state h2 { margin: 20px 0 7px; color: #263851; font-size: 22px; font-weight: 640; letter-spacing: -.025em; }
.suggestion-list { display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)); gap: 10px; margin-top: 28px; }
.suggestion-list button { display: grid; grid-template-columns: 18px minmax(0, 1fr) 15px; min-width: 0; align-items: start; gap: 9px; padding: 13px 11px; border: 1px solid #e3e8ef; border-radius: 9px; color: #61728b; background: #fff; text-align: left; cursor: pointer; }
.suggestion-list button:hover { border-color: #bfd0f0; color: var(--blue); background: #f9fbff; }
.suggestion-list button > span { min-width: 0; }
.suggestion-list strong, .suggestion-list small { display: block; overflow-wrap: anywhere; }
.suggestion-list strong { color: #32445d; font-size: 12px; font-weight: 610; line-height: 1.5; }
.suggestion-list small { margin-top: 5px; color: #8592a4; font-size: 11px; line-height: 1.45; }
.message-row { display: flex; align-items: flex-start; gap: 10px; margin: 0 auto 23px; max-width: 760px; }
.message-row.user { justify-content: flex-end; }
.message-avatar { display: grid; width: 29px; height: 29px; flex: 0 0 29px; place-items: center; border: 1px solid #dce6f7; border-radius: 50%; color: #2855a3; background: #f0f5ff; }
.message-content { min-width: 0; max-width: min(78%, 640px); }
.user-message { display: inline-block; margin: 0; padding: 10px 14px; border: 1px solid #d8e2f4; border-radius: 13px 13px 3px 13px; color: #26436f; background: #eff4fd; font-size: 13px; line-height: 1.75; white-space: pre-wrap; overflow-wrap: anywhere; }
.answer-body { color: #35465d; font-size: 13px; line-height: 1.85; overflow-wrap: anywhere; }
.answer-body :deep(p) { margin: 0 0 10px; }
.answer-body :deep(p:last-child), .answer-body :deep(ul:last-child), .answer-body :deep(ol:last-child) { margin-bottom: 0; }
.answer-body :deep(ul), .answer-body :deep(ol) { padding-left: 21px; }
.answer-body :deep(code) { padding: 2px 4px; border-radius: 4px; background: #f0f3f7; font-size: .92em; }
.evidence-panel { margin-top: 13px; border-top: 1px solid #edf0f4; color: #576983; font-size: 12px; }
.evidence-panel summary { padding: 11px 0 6px; color: #516680; cursor: pointer; }
.evidence-section { margin-top: 9px; }
.evidence-section h3 { margin: 0 0 6px; color: #435874; font-size: 11px; font-weight: 650; }
.evidence-section ul { display: grid; gap: 7px; margin: 0; padding: 0; list-style: none; }
.evidence-section li { display: grid; gap: 3px; padding: 8px 10px; border-radius: 7px; background: #f6f8fb; }
.evidence-section strong { color: #415575; font-size: 11px; font-weight: 610; }
.evidence-section span { color: #74829a; font-size: 11px; line-height: 1.6; }
.references { white-space: pre-wrap; line-height: 1.7; overflow-wrap: anywhere; }
.actual-steps { display: grid; gap: 8px; margin: 12px 0 0; padding: 0; list-style: none; }
.actual-steps li { display: flex; align-items: flex-start; gap: 8px; color: #61728a; font-size: 11px; line-height: 1.5; }
.actual-steps li > svg { flex: 0 0 auto; margin-top: 1px; color: #377a5c; }
.actual-steps small { display: block; margin-top: 2px; color: #8b97a8; font-size: 10px; }
.inline-error { margin: 9px 0 0; color: var(--danger); font-size: 12px; }
.pending-row { display: flex; max-width: 760px; align-items: center; gap: 10px; margin: 0 auto; color: #7a889b; font-size: 12px; }
.spinner { animation: spin 1s linear infinite; }
@keyframes spin { to { transform: rotate(360deg); } }
.composer { padding: 11px 16px 13px; border-top: 1px solid #edf0f4; background: #fff; }
.composer textarea { display: block; width: 100%; min-height: 54px; resize: vertical; padding: 10px 2px; border: 0; color: #34465f; background: transparent; font-size: 13px; line-height: 1.6; }
.composer textarea:focus { outline: none; }
.composer textarea::placeholder { color: #9aa6b5; }
.composer-footer { display: flex; align-items: center; justify-content: space-between; gap: 10px; color: #65758b; font-size: 12px; line-height: 1.5; }
.send-button { min-height: 33px; padding-inline: 11px; font-size: 12px; }
.service-rail { display: grid; gap: 13px; }
.rail-section { min-width: 0; padding: 16px 14px 7px; border: 1px solid var(--line); border-radius: 11px; background: #fff; }
.rail-heading { display: flex; align-items: baseline; justify-content: space-between; gap: 6px; padding: 0 2px 10px; }
.rail-heading h2 { margin: 0; color: #31445d; font-size: 14px; font-weight: 650; }
.action-link { display: grid; grid-template-columns: 32px minmax(0, 1fr) 15px; align-items: center; gap: 9px; min-width: 0; padding: 11px 2px; border-top: 1px solid #f0f2f6; color: #8a97aa; text-decoration: none; }
.action-link:hover { color: var(--blue); }
.action-link > span:nth-child(2) { min-width: 0; }
.action-link strong, .action-link small { display: block; overflow-wrap: anywhere; }
.action-link strong { color: #34465e; font-size: 12px; font-weight: 610; }
.action-link:hover strong { color: var(--blue); }
.action-link small { margin-top: 4px; color: #8a96a7; font-size: 10px; line-height: 1.45; }
.action-icon { display: grid; width: 32px; height: 32px; place-items: center; border-radius: 8px; }
.leave-icon { color: #3d64ad; background: #eff4ff; }
.expense-icon { color: #59704a; background: #f0f6ea; }
.records-icon { color: #86633c; background: #fbf4e9; }
.sr-only { position: absolute; width: 1px; height: 1px; overflow: hidden; clip: rect(0, 0, 0, 0); white-space: nowrap; }

@media (max-width: 1110px) {
  .assistant-layout { grid-template-columns: minmax(0, 1fr); }
  .conversation { height: min(680px, calc(100dvh - 270px)); }
  .service-rail { grid-row: 1; }
  .rail-section { display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)); gap: 12px; padding: 10px 16px; }
  .rail-heading, .action-link > svg { display: none; }
  .action-link { grid-template-columns: auto minmax(0, 1fr); padding: 0; border-top: none; }
}
@media (max-width: 620px) {
  .assistant-heading { display: none; }
  .assistant-layout { gap: 12px; }
  .conversation { height: calc(100dvh - 175px); min-height: 438px; grid-template-rows: 56px minmax(230px, 1fr) auto; }
  .conversation-topline { padding: 0 8px; }
  .chat-modes a { padding: 8px; }
  .rail-section { gap: 4px; padding: 10px 4px; }
  .action-link { display: flex; gap: 4px; justify-content: center; }
  .action-link small { display: none; }
  .action-icon { width: 26px; height: 26px; }
  .suggestion-list { grid-template-columns: minmax(0, 1fr); gap: 7px; margin-top: 19px; }
  .suggestion-list button { grid-template-columns: 18px minmax(0, 1fr) 15px; padding: 10px; }
  .welcome-state h2 { margin-top: 15px; font-size: 20px; }
  .conversation-scroll { padding: 18px 14px; }
  .message-content { max-width: 88%; }
  .composer { padding: 9px 12px 11px; }
}
@media (max-width: 365px) {
  .chat-modes svg, .action-icon { display: none; }
}
@media (prefers-reduced-motion: reduce) {
  .spinner { animation: none; }
  .conversation-scroll { scroll-behavior: auto; }
}
</style>

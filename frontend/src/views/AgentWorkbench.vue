<template>
  <section class="assistant-workspace">
    <header class="page-heading assistant-heading">
      <div>
        <h1>{{ policy ? '制度查询' : 'AI 助手' }}</h1>
        <p>{{ policy || !canUseServices ? '查阅企业制度、办理条件和所需材料。' : '咨询企业制度、查询假期余额，或申请请假和报销。' }}</p>
      </div>
    </header>

    <div class="assistant-layout">
      <section class="conversation surface" aria-label="AI 助手对话">
        <div class="conversation-topline">
          <nav class="chat-modes" aria-label="助手功能">
            <RouterLink :to="{ name: 'assistant' }"><MessageSquareText :size="16" aria-hidden="true" />{{ canUseServices ? '咨询与办理' : '知识问答' }}</RouterLink>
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
            <p v-if="documentError" class="inline-error" role="alert">{{ documentError }}</p>
            <p v-else-if="demo === false && documents?.length === 0" class="library-empty">
              暂无可检索的文档。<RouterLink v-if="canManageKnowledge" :to="{ name: 'knowledge' }">上传制度文档</RouterLink>
            </p>
            <div v-if="suggestions.length" class="suggestion-list" aria-label="快捷操作">
              <button v-for="item in suggestions" :key="item.title" type="button" @click="item.run()">
                <component :is="item.icon" :size="17" aria-hidden="true" />
                <span><strong>{{ item.title }}</strong><small>{{ item.hint }}</small></span>
                <ArrowUpRight :size="15" aria-hidden="true" />
              </button>
            </div>
          </div>

          <TransitionGroup name="list-fade" tag="div" class="message-list">
          <article v-for="message in messages" :key="message.id" :class="['message-row', message.role]">
            <span v-if="message.role === 'assistant'" class="message-avatar"><Bot :size="16" aria-hidden="true" /></span>
            <div class="message-content">
              <p v-if="message.role === 'user'" class="user-message">{{ message.text }}</p>
              <template v-else>
                <GatewayDecisionCard
                  v-if="message.response && message.response.responseType !== 'KNOWLEDGE'"
                  :response="message.response"
                  :busy="pending"
                  @confirm="resolveConfirmation(message, 'confirm')"
                  @cancel="resolveConfirmation(message, 'cancel')"
                />
                <KnowledgeAnswerCard
                  v-else-if="message.response || message.text"
                  class="message-stream"
                  :content="message.response?.content || message.text"
                  :citations="message.response?.citations || message.sources"
                  :rewritten-query="message.response?.rewrittenQuery"
                  :search-strategy="message.response?.searchStrategy"
                  :retrieval-time-ms="message.response?.retrievalTimeMs"
                  :show-missing-sources="!message.error && (!pending || message !== messages[messages.length - 1])"
                />
                <span v-else-if="pending && !message.error" class="pending-row" role="status">
                  <LoaderCircle :size="15" class="spinner" aria-hidden="true" /> 正在处理你的问题…
                </span>
                <p v-if="message.response?.traceId" class="trace">
                  Trace ID · {{ message.response.traceId }}
                  <RouterLink v-if="user.permissions.includes('AUDIT_READ')" :to="{ name: 'operations', query: { traceId: message.response.traceId } }">查看调用链</RouterLink>
                </p>
                <p v-if="message.error" class="inline-error" role="alert">{{ message.error }}</p>
              </template>
            </div>
          </article>
          </TransitionGroup>

        </div>

        <form class="composer" @submit.prevent="sendMessage()">
          <label class="sr-only" for="assistant-message">输入问题</label>
          <textarea id="assistant-message" v-model="draft" rows="2" maxlength="2000" :disabled="pending" :placeholder="policy || !canUseServices ? '输入想了解的制度问题…' : '输入问题或描述你要办理的事项…'" @keydown.enter.exact="onEnter"></textarea>
          <div class="composer-footer">
            <span>{{ policy || !canUseServices ? '仅查询制度和参考来源' : '请假和报销申请会在你确认后提交。' }}</span>
            <button class="primary-btn send-button" type="submit" :disabled="pending || !draft.trim()">
              {{ pending ? '处理中…' : '发送' }}<Send :size="15" aria-hidden="true" />
            </button>
          </div>
        </form>
      </section>

      <aside class="service-rail">
        <section v-if="canUseServices" class="rail-section direct-actions">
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
          <RouterLink :to="{ name: 'tickets' }" class="action-link">
            <span class="action-icon leave-icon"><Headset :size="17" aria-hidden="true" /></span>
            <span><strong>服务工单</strong><small>整理诉求并提交给服务台</small></span>
            <ChevronRight :size="16" aria-hidden="true" />
          </RouterLink>
        </section>
        <GatewayPolicies />
      </aside>
    </div>
  </section>
</template>

<script setup lang="ts">
import { isAxiosError } from "axios";
import { computed, inject, nextTick, onActivated, onBeforeUnmount, reactive, ref, TransitionGroup, type ComputedRef } from "vue";
import { RouterLink, useRouter } from "vue-router";
import {
  ArrowUpRight,
  Bot,
  BookOpenText,
  CalendarDays,
  CalendarPlus,
  ChevronRight,
  ClipboardList,
  Headset,
  LoaderCircle,
  MessageSquareText,
  ReceiptText,
  RotateCcw,
  Send,
  Sparkles,
  Upload,
  UsersRound
} from "@lucide/vue";
import GatewayDecisionCard from "../components/GatewayDecisionCard.vue";
import KnowledgeAnswerCard from "../components/KnowledgeAnswerCard.vue";
import GatewayPolicies from "../components/GatewayPolicies.vue";
import { cancelGatewayTool, confirmGatewayTool, extractErrorMessage, listSearchableDocuments, requestGatewayTool, streamPolicyAnswer } from "../services/enterpriseApi";
import type { GatewayCitation, GatewayToolResponse, UserProfile } from "../types/enterprise";

interface ChatMessage {
  id: string;
  role: "user" | "assistant";
  text: string;
  sources?: GatewayCitation[];
  response?: GatewayToolResponse;
  error?: string;
}

const props = defineProps<{ user: UserProfile; policy?: boolean }>();
const canUseServices = computed(() => props.user.permissions.includes("EMPLOYEE_SELF_SERVICE"));
const onBehalf = computed(() => props.user.permissions.includes("EMPLOYEE_DIRECTORY_READ"));
const router = useRouter();
const demo = inject<ComputedRef<boolean | undefined>>("demo");
const canManageKnowledge = computed(() => props.user.permissions.includes("KNOWLEDGE_MANAGE"));
const documents = ref<string[] | null>(null);
const documentError = ref("");

onActivated(async () => {
  documentError.value = "";
  try {
    documents.value = await listSearchableDocuments();
  } catch (cause) {
    documents.value = null;
    documentError.value = extractErrorMessage(cause);
  }
});

const policySuggestions = computed(() => {
  if (demo?.value) return [
    { title: "查找请假制度", hint: "直属主管初审，HR 终审", icon: BookOpenText, run: () => sendMessage("请按公司制度说明请假审批流程") },
    { title: "报销规定", hint: "加班打车所需凭证", icon: ReceiptText, run: () => sendMessage("工作日加班打车需要什么凭证？") },
    { title: "考勤制度", hint: "弹性工作制的签到时间", icon: CalendarDays, run: () => sendMessage("弹性工作制的签到时间是什么？") }
  ];
  return (documents.value || []).slice(0, 3).map(filename => {
    const title = filename.replace(/\.md$/i, "");
    return { title, hint: "查看文档要点", icon: BookOpenText, run: () => sendMessage(`请根据知识库概括《${title}》的主要内容。`) };
  });
});

const suggestions = computed(() => {
  const policies = policySuggestions.value;
  if (props.policy) return policies;
  const featured = policies.slice(0, 1);
  if (canManageKnowledge.value) return [
    ...featured,
    { title: "导入员工", hint: "建立账号和假期余额", icon: UsersRound, run: () => router.push({ name: "users" }) },
    { title: "知识库管理", hint: "上传或更新制度", icon: Upload, run: () => router.push({ name: "knowledge" }) }
  ];
  if (!canUseServices.value) return policies;
  return [
    ...featured,
    onBehalf.value
      ? { title: "查询员工余额", hint: "在目录中选择员工", icon: CalendarDays, run: () => router.push({ name: "people" }) }
      : { title: "查询假期余额", hint: "查看当前可用天数", icon: CalendarDays, run: () => sendMessage("查一下我的假期余额") },
    { title: onBehalf.value ? "代办报销" : "申请报销", hint: "填写类型、金额和用途", icon: ReceiptText,
      run: () => router.push({ name: "people", query: { action: "reimbursement" } }) }
  ];
});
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
      await streamPolicyAnswer(query, chunk => {
        reply.text += chunk;
        void scrollToBottom();
      }, sources => { reply.sources = sources; }, controller.signal);
      if (!reply.text.trim()) reply.error = "暂时无法生成答复，请稍后再试。";
    } else {
      reply.response = await requestGatewayTool(query, chatId);
    }
  } catch (error) {
    reply.error = extractErrorMessage(error);
  } finally {
    pending.value = false;
    await scrollToBottom();
  }
}

async function resolveConfirmation(message: ChatMessage, action: "confirm" | "cancel"): Promise<void> {
  const response = message.response;
  if (pending.value || !response?.confirmationToken || !response.confirmationRequired) return;
  pending.value = true;
  message.error = "";
  try {
    const resolve = action === "confirm" ? confirmGatewayTool : cancelGatewayTool;
    message.response = await resolve(response.confirmationToken, chatId);
  } catch (error) {
    if (isAxiosError(error) && error.response?.status === 400) {
      response.confirmationToken = null;
    }
    message.error = extractErrorMessage(error);
  } finally {
    pending.value = false;
  }
}

function startNewConversation(): void {
  if (pending.value) return;
  messages.value = [];
  chatId = createClientId();
  draft.value = "";
}

async function scrollToBottom(): Promise<void> {
  await nextTick();
  const panel = conversationElement.value;
  if (panel) panel.scrollTop = panel.scrollHeight;
}
</script>

<style scoped>
.assistant-workspace { min-width: 0; color: var(--ink); }
.assistant-heading { align-items: center; margin-bottom: 18px; }
.assistant-layout { display: grid; grid-template-columns: minmax(0, 1fr) 260px; gap: 20px; align-items: start; }
.conversation {
  display: grid;
  grid-template-rows: 58px minmax(230px, 1fr) auto;
  min-width: 0;
  height: min(760px, calc(100dvh - 190px));
  min-height: 460px;
  overflow: hidden;
  box-shadow: var(--shadow-md);
}
.message-list { display: grid; gap: 0; }
.conversation-topline { display: flex; align-items: center; justify-content: space-between; padding: 0 19px; border-bottom: 1px solid var(--line); background: var(--surface); }
.chat-modes { display: flex; gap: 5px; }
.chat-modes a { display: flex; align-items: center; gap: 6px; padding: 8px 11px; border-radius: 7px; color: var(--ink-secondary); text-decoration: none; font-size: 13px; }
.chat-modes a:hover { background: var(--canvas); }
.chat-modes a.router-link-exact-active { color: var(--primary); background: var(--accent-soft); font-weight: 600; }
.quiet-button { display: inline-flex; align-items: center; gap: 6px; padding: 7px 9px; border: 0; border-radius: 7px; color: var(--muted); background: transparent; font-size: 12px; cursor: pointer; }
.quiet-button:hover:not(:disabled) { color: var(--primary); background: var(--primary-soft); }
.quiet-button:disabled { opacity: .5; cursor: wait; }
.conversation-scroll { min-height: 0; overflow: auto; padding: 25px clamp(17px, 3vw, 38px); scroll-behavior: smooth; }
.welcome-state { max-width: 630px; margin: 12px auto 0; }
.library-empty { color: var(--muted); font-size: 13px; }
.library-empty a { color: var(--primary); }
.welcome-mark { display: grid; width: 44px; height: 44px; place-items: center; border: 1px solid var(--line); border-radius: 14px; color: var(--primary); background: var(--accent-soft); }
.welcome-state h2 { margin: 20px 0 7px; color: var(--ink); font-size: 22px; font-weight: 640; letter-spacing: -.025em; }
.suggestion-list { display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)); gap: 10px; margin-top: 28px; }
.suggestion-list button { display: grid; grid-template-columns: 18px minmax(0, 1fr) 15px; min-width: 0; align-items: start; gap: 9px; padding: 13px 11px; border: 1px solid var(--line); border-radius: 9px; color: var(--muted); background: var(--surface); text-align: left; cursor: pointer; }
.suggestion-list button:hover { border-color: var(--accent); color: var(--primary); background: var(--primary-soft); }
.suggestion-list button > span { min-width: 0; }
.suggestion-list strong, .suggestion-list small { display: block; overflow-wrap: anywhere; }
.suggestion-list strong { color: var(--ink); font-size: 12px; font-weight: 610; line-height: 1.5; }
.suggestion-list small { margin-top: 5px; color: var(--muted); font-size: 11px; line-height: 1.45; }
.message-row { display: flex; align-items: flex-start; gap: 10px; margin: 0 auto 23px; max-width: 760px; }
.message-row.user { justify-content: flex-end; }
.message-avatar { display: grid; width: 30px; height: 30px; flex: 0 0 30px; place-items: center; border: 1px solid var(--line); border-radius: 50%; color: var(--primary); background: var(--accent-soft); }
.message-content { min-width: 0; max-width: min(78%, 640px); }
.user-message {
  display: inline-block;
  margin: 0;
  padding: 11px 15px;
  border: 1px solid var(--line);
  border-radius: 16px 16px 4px 16px;
  color: var(--ink);
  background: var(--primary-soft);
  font-size: 13px;
  line-height: 1.75;
  white-space: pre-wrap;
  overflow-wrap: anywhere;
  animation: fade-rise var(--duration-normal) var(--ease-out);
}
.assistant .message-content { width: 100%; max-width: calc(100% - 39px); }
.trace { margin: 9px 0 0; color: var(--muted); font-size: 10px; overflow-wrap: anywhere; }
.trace a { display: inline-block; margin-left: 10px; color: var(--primary); font-size: 12px; }
.inline-error { margin: 9px 0 0; color: var(--danger); font-size: 12px; }
.pending-row { display: flex; max-width: 760px; align-items: center; gap: 10px; margin: 0 auto; color: var(--muted); font-size: 12px; }
.spinner { animation: spin 1s linear infinite; }
@keyframes spin { to { transform: rotate(360deg); } }
.composer { padding: 11px 16px 13px; border-top: 1px solid var(--line); background: var(--surface); }
.composer textarea { display: block; width: 100%; min-height: 54px; resize: vertical; padding: 10px 2px; border: 0; color: var(--ink); background: transparent; font-size: 13px; line-height: 1.6; }
.composer textarea:focus { outline: none; }
.composer textarea::placeholder { color: var(--muted); }
.composer-footer { display: flex; align-items: center; justify-content: space-between; gap: 10px; color: var(--muted); font-size: 12px; line-height: 1.5; }
.send-button { min-height: 33px; padding-inline: 11px; font-size: 12px; }
.service-rail { display: grid; min-width: 0; gap: 13px; }
.rail-section { min-width: 0; padding: 16px 14px 7px; border: 1px solid var(--line); border-radius: 11px; background: var(--surface); }
.rail-heading { display: flex; align-items: baseline; justify-content: space-between; gap: 6px; padding: 0 2px 10px; }
.rail-heading h2 { margin: 0; color: var(--ink); font-size: 14px; font-weight: 650; }
.action-link { display: grid; grid-template-columns: 32px minmax(0, 1fr) 15px; align-items: center; gap: 9px; min-width: 0; padding: 11px 2px; border-top: 1px solid var(--line); color: var(--muted); text-decoration: none; }
.action-link:hover { color: var(--primary); }
.action-link > span:nth-child(2) { min-width: 0; }
.action-link strong, .action-link small { display: block; overflow-wrap: anywhere; }
.action-link strong { color: var(--ink); font-size: 12px; font-weight: 610; }
.action-link:hover strong { color: var(--primary); }
.action-link small { margin-top: 4px; color: var(--muted); font-size: 10px; line-height: 1.45; }
.action-icon { display: grid; width: 32px; height: 32px; place-items: center; border-radius: 8px; }
.leave-icon { color: var(--primary); background: var(--accent-soft); }
.expense-icon { color: var(--success); background: var(--success-soft); }
.records-icon { color: var(--warning); background: var(--warning-soft); }
.sr-only { position: absolute; width: 1px; height: 1px; overflow: hidden; clip: rect(0, 0, 0, 0); white-space: nowrap; }

@media (max-width: 1110px) {
  .assistant-layout { grid-template-columns: minmax(0, 1fr); }
  .conversation { height: min(680px, calc(100dvh - 270px)); }
  .service-rail { display: contents; }
  .rail-section { grid-row: 1; display: grid; grid-template-columns: repeat(4, minmax(0, 1fr)); gap: 12px; padding: 10px 16px; }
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
  .action-link { display: flex; flex-direction: column; gap: 4px; justify-content: center; text-align: center; }
  .action-link strong { font-size: 11px; }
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

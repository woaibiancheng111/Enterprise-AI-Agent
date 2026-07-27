<template>
  <div class="gateway-console">
    <section v-if="!currentUser" class="login-shell">
      <div class="login-product">
        <div class="product-mark">
          <ShieldCheck :size="28" :stroke-width="1.8" />
        </div>
        <p class="product-kicker">ENTERPRISE AI CONTROL PLANE</p>
        <h1>Enterprise AI Assistant</h1>
        <p class="product-summary">
          面向员工的知识问答与业务办理入口
        </p>
        <div class="login-signals">
          <div>
            <strong>ASK</strong>
            <span>自然表达默认检索知识库</span>
          </div>
          <div>
            <strong>GROUND</strong>
            <span>回答附带可核验来源</span>
          </div>
          <div>
            <strong>GOVERN</strong>
            <span>业务操作经过权限与确认</span>
          </div>
        </div>
      </div>

      <form class="login-form" @submit.prevent="onLogin">
        <header>
          <span>SECURE ACCESS</span>
          <h2>登录企业助手</h2>
          <p>账号角色决定可访问的数据与可办理的业务。</p>
        </header>

        <label>
          <span>账号</span>
          <input
            v-model.trim="loginForm.username"
            autocomplete="username"
            placeholder="zhangsan"
          />
        </label>
        <label>
          <span>密码</span>
          <input
            v-model="loginForm.password"
            type="password"
            autocomplete="current-password"
            placeholder="123456"
          />
        </label>

        <button class="login-button" type="submit" :disabled="loginLoading">
          <LockKeyhole :size="17" />
          {{ loginLoading ? "验证中..." : "登录" }}
        </button>
        <p v-if="loginError" class="login-error">{{ loginError }}</p>

        <div class="demo-accounts">
          <span>演示身份</span>
          <div>
            <button type="button" @click="fillDemoUser('zhangsan')">员工</button>
            <button type="button" @click="fillDemoUser('hr_admin')">HR</button>
            <button type="button" @click="fillDemoUser('admin')">Admin</button>
          </div>
        </div>
      </form>
    </section>

    <div v-else class="console-layout">
      <aside class="console-sidebar">
        <header class="sidebar-brand">
          <span><ShieldCheck :size="21" /></span>
          <div>
            <strong>Agent Gateway</strong>
            <small>CONTROL PLANE</small>
          </div>
        </header>

        <section class="identity-block">
          <div class="identity-avatar">{{ currentUser.displayName.slice(0, 1) }}</div>
          <div>
            <strong>{{ currentUser.displayName }}</strong>
            <span>{{ currentUser.role }} · {{ currentUser.employeeId || "GLOBAL" }}</span>
          </div>
        </section>

        <div class="scenario-stack">
        <nav class="scenario-nav" aria-label="治理验证场景">
          <span class="nav-label">业务能力</span>
          <button
            v-for="scenario in demoScenarios"
            :key="scenario.code"
            type="button"
            :disabled="busy"
            @click="sendMessage(scenario.prompt)"
          >
            <component :is="scenario.icon" :size="17" />
            <div>
              <strong>{{ scenario.name }}</strong>
              <small>{{ scenario.outcome }}</small>
            </div>
            <ArrowRight :size="15" />
          </button>
        </nav>

        <nav class="scenario-nav knowledge-nav" aria-label="知识检索场景">
          <span class="nav-label">知识检索</span>
          <button
            v-for="scenario in knowledgeScenarios"
            :key="scenario.code"
            type="button"
            :disabled="busy"
            @click="sendMessage(scenario.prompt)"
          >
            <component :is="scenario.icon" :size="17" />
            <div>
              <strong>{{ scenario.name }}</strong>
              <small>{{ scenario.outcome }}</small>
            </div>
            <ArrowRight :size="15" />
          </button>
        </nav>
        </div>

        <footer class="sidebar-footer">
          <RouterLink to="/workspace" title="打开业务后台">
            <ExternalLink :size="16" />
            业务后台
          </RouterLink>
          <button type="button" title="退出登录" @click="onLogout">
            <LogOut :size="16" />
            退出
          </button>
        </footer>
      </aside>

      <main class="console-main">
        <header class="console-topbar">
          <div>
            <span>ENTERPRISE AGENT CONTROL PLANE</span>
            <h2>企业知识与业务助手</h2>
          </div>
          <div class="service-state">
            <span :class="healthTone"></span>
            <div>
              <strong>{{ healthLabel }}</strong>
              <small>Spring Boot · JWT · MySQL</small>
            </div>
            <button
              type="button"
              title="刷新服务状态"
              aria-label="刷新服务状态"
              @click="refreshHealth"
            >
              <RefreshCw :class="{ spinning: healthLoading }" :size="16" />
            </button>
          </div>
          <button
            type="button"
            class="mobile-logout"
            title="退出登录"
            aria-label="退出登录"
            @click="onLogout"
          >
            <LogOut :size="16" />
          </button>
        </header>

        <section class="policy-flow" aria-label="网关处理链路">
          <article v-for="(step, index) in gatewayFlow" :key="step.code">
            <span class="step-icon"><component :is="step.icon" :size="16" /></span>
            <div>
              <small>{{ step.code }}</small>
              <strong>{{ step.name }}</strong>
            </div>
            <ArrowRight v-if="index < gatewayFlow.length - 1" class="step-arrow" :size="14" />
          </article>
        </section>

        <div class="workspace-grid">
          <section class="chat-workspace">
            <header class="workspace-header">
              <div>
                <span>REQUEST CONSOLE</span>
                <strong>自然语言助手</strong>
              </div>
              <span class="session-chip">{{ chatId }}</span>
            </header>

            <div ref="messageListRef" class="message-list">
              <div class="system-message">
                <Server :size="16" />
                <span>知识库与 {{ currentUser.role }} 业务权限已就绪</span>
              </div>

              <template v-for="message in messages" :key="message.id">
                <div v-if="message.role === 'user'" class="user-message">
                  <span>YOU</span>
                  <p>{{ message.text }}</p>
                </div>
                <div v-else-if="message.role === 'error'" class="error-message">
                  <CircleX :size="16" />
                  <p>{{ message.text }}</p>
                </div>
                <KnowledgeAnswerCard
                  v-else-if="message.response?.responseType === 'KNOWLEDGE' && message.response.success"
                  :response="message.response"
                />
                <GatewayDecisionCard
                  v-else-if="message.response"
                  :response="message.response"
                  :busy="busy"
                  :confirmed="isConfirmed(message.response.confirmationToken)"
                  @confirm="confirmExecution"
                  @cancel="cancelExecution"
                />
              </template>

              <div v-if="busy" class="processing-row">
                <span></span>
                <p>正在理解问题并查找依据</p>
              </div>
            </div>

            <form class="request-composer" @submit.prevent="sendMessage()">
              <textarea
                ref="inputRef"
                v-model="inputMessage"
                rows="2"
                maxlength="2000"
                placeholder="直接提问，或描述需要办理的业务"
                :disabled="busy"
                @keydown.enter.exact.prevent="sendMessage()"
              ></textarea>
              <div class="composer-footer">
                <span>{{ inputMessage.length }} / 2000</span>
                <button
                  type="submit"
                  :disabled="busy || !inputMessage.trim()"
                  title="发送消息"
                  aria-label="发送消息"
                >
                  <Send :size="18" />
                </button>
              </div>
            </form>
          </section>

          <GovernancePanel
            :policies="gatewayPolicies"
            :audits="gatewayAuditLogs"
            :can-audit="canAudit"
            :loading="auditLoading"
            :users="userAccounts"
            :can-manage-users="canManageUsers"
            :users-loading="usersLoading"
            :current-user-id="currentUser.userId"
            :documents="knowledgeDocuments"
            :can-manage-knowledge="canManageKnowledge"
            :knowledge-loading="knowledgeLoading"
            @refresh="refreshAudit"
            @refresh-users="refreshUsers"
            @update-user="changeUserAccess"
            @refresh-knowledge="refreshKnowledge"
            @upload-document="addKnowledgeDocument"
            @delete-document="removeKnowledgeDocument"
          />
        </div>
      </main>
    </div>
  </div>
</template>

<script setup lang="ts">
import { computed, nextTick, onMounted, ref, type Component } from "vue";
import { RouterLink } from "vue-router";
import axios from "axios";
import {
  Activity,
  ArrowRight,
  BookOpenText,
  CircleCheck,
  CircleX,
  ExternalLink,
  Fingerprint,
  LockKeyhole,
  LogOut,
  RefreshCw,
  ScrollText,
  Send,
  Server,
  ShieldCheck,
  ShieldX,
  TriangleAlert,
  UserRoundCheck
} from "@lucide/vue";
import GatewayDecisionCard from "../components/GatewayDecisionCard.vue";
import GovernancePanel from "../components/GovernancePanel.vue";
import KnowledgeAnswerCard from "../components/KnowledgeAnswerCard.vue";
import {
  checkHealth,
  cancelGatewayTool,
  clearAuthToken,
  confirmGatewayTool,
  deleteDocument,
  getAuthToken,
  getCurrentUser,
  listDocuments,
  listGatewayAuditLogs,
  listGatewayPolicies,
  listUserAccounts,
  login,
  requestGatewayTool,
  updateUserAccess,
  uploadDocument
} from "../services/enterpriseApi";
import type {
  AccessPermission,
  GatewayAuditLog,
  GatewayPolicyCard,
  GatewayToolResponse,
  UserAccount,
  UserProfile,
  UserRole
} from "../types/enterprise";

interface ConsoleMessage {
  id: string;
  role: "user" | "gateway" | "error";
  text?: string;
  response?: GatewayToolResponse;
}

interface DemoScenario {
  code: string;
  name: string;
  outcome: string;
  prompt: string;
  icon: Component;
}

const currentUser = ref<UserProfile | null>(null);
const loginForm = ref({ username: "zhangsan", password: "123456" });
const loginLoading = ref(false);
const loginError = ref("");
const inputMessage = ref("");
const busy = ref(false);
const messages = ref<ConsoleMessage[]>([]);
const confirmedTokens = ref<string[]>([]);
const chatId = ref("default-user");
const gatewayPolicies = ref<GatewayPolicyCard[]>([]);
const gatewayAuditLogs = ref<GatewayAuditLog[]>([]);
const userAccounts = ref<UserAccount[]>([]);
const knowledgeDocuments = ref<string[]>([]);
const auditLoading = ref(false);
const usersLoading = ref(false);
const knowledgeLoading = ref(false);
const healthLoading = ref(false);
const healthState = ref<"online" | "offline" | "checking">("checking");
const messageListRef = ref<HTMLElement | null>(null);
const inputRef = ref<HTMLTextAreaElement | null>(null);

const employeeScenarios: DemoScenario[] = [
  {
    code: "allow",
    name: "本人数据查询",
    outcome: "ALLOW · LOW",
    prompt: "查一下我的假期余额",
    icon: CircleCheck
  },
  {
    code: "deny",
    name: "跨员工访问",
    outcome: "DENY · LOW",
    prompt: "帮我查询李四的假期余额",
    icon: ShieldX
  },
  {
    code: "confirm",
    name: "业务写入操作",
    outcome: "CONFIRM · HIGH",
    prompt: "我想申请交通费报销 80 元",
    icon: TriangleAlert
  },
  {
    code: "fail-closed",
    name: "未注册操作",
    outcome: "DENY · SAFE",
    prompt: "帮我执行一个未注册的神秘操作",
    icon: CircleX
  }
];

const managerScenarios: DemoScenario[] = [
  {
    code: "cross-employee-allow",
    name: "按姓名授权访问",
    outcome: "ALLOW · AUDIT",
    prompt: "帮我查询张三的假期余额",
    icon: ShieldCheck
  },
  {
    code: "employee-profile",
    name: "员工资料查询",
    outcome: "ALLOW · AUDIT",
    prompt: "帮我查询李四的基本信息",
    icon: CircleCheck
  },
  {
    code: "confirm",
    name: "跨员工写入操作",
    outcome: "CONFIRM · HIGH",
    prompt: "帮张三申请交通费报销 80 元",
    icon: TriangleAlert
  },
  employeeScenarios[3]
];

const adminScenarios: DemoScenario[] = [
  {
    code: "admin-employee-deny",
    name: "员工数据隔离",
    outcome: "DENY · ADMIN",
    prompt: "帮我查询张三的假期余额",
    icon: ShieldX
  },
  {
    code: "admin-write-deny",
    name: "业务写入隔离",
    outcome: "DENY · ADMIN",
    prompt: "帮张三申请交通费报销 80 元",
    icon: ShieldX
  },
  employeeScenarios[3]
];

const knowledgeScenarios: DemoScenario[] = [
  {
    code: "natural-leave-question",
    name: "口语化咨询",
    outcome: "RAG · DEFAULT",
    prompt: "怎么请病假",
    icon: BookOpenText
  },
  {
    code: "leave-policy",
    name: "请假制度",
    outcome: "RAG · CITATION",
    prompt: "请按公司制度说明年假申请流程和注意事项",
    icon: BookOpenText
  },
  {
    code: "expense-policy",
    name: "报销标准",
    outcome: "HYBRID · RERANK",
    prompt: "差旅报销需要哪些材料，有什么时限要求？",
    icon: BookOpenText
  }
];

const gatewayFlow = [
  { code: "01 UNDERSTAND", name: "理解问题", icon: Fingerprint },
  { code: "02 RETRIEVE", name: "知识检索", icon: BookOpenText },
  { code: "03 GOVERN", name: "业务权限", icon: UserRoundCheck },
  { code: "04 RESPOND", name: "回答或执行", icon: Activity },
  { code: "05 AUDIT", name: "审计落库", icon: ScrollText }
] as const;

function hasPermission(permission: AccessPermission): boolean {
  return currentUser.value?.permissions?.includes(permission) ?? false;
}

const canAudit = computed(() => hasPermission("AUDIT_READ"));
const canManageUsers = computed(() => hasPermission("USER_MANAGE"));
const canManageKnowledge = computed(() => hasPermission("KNOWLEDGE_MANAGE"));
const canReadEmployeeDirectory = computed(() => hasPermission("EMPLOYEE_DIRECTORY_READ"));

const demoScenarios = computed(() => {
  if (canReadEmployeeDirectory.value) return managerScenarios;
  if (canManageUsers.value) return adminScenarios;
  return employeeScenarios;
});

const healthTone = computed(() => ({
  online: healthState.value === "online",
  offline: healthState.value === "offline",
  checking: healthState.value === "checking"
}));

const healthLabel = computed(() => {
  if (healthState.value === "online") return "Gateway Online";
  if (healthState.value === "offline") return "Gateway Offline";
  return "Checking";
});

function createId(): string {
  if (typeof crypto !== "undefined" && typeof crypto.randomUUID === "function") {
    return crypto.randomUUID();
  }
  return `${Date.now()}-${Math.random().toString(16).slice(2)}`;
}

function fillDemoUser(username: "zhangsan" | "hr_admin" | "admin"): void {
  loginForm.value = { username, password: "123456" };
  loginError.value = "";
}

async function onLogin(): Promise<void> {
  if (!loginForm.value.username || !loginForm.value.password || loginLoading.value) return;
  loginLoading.value = true;
  loginError.value = "";
  try {
    const result = await login(loginForm.value.username, loginForm.value.password);
    currentUser.value = result.user;
    chatId.value = result.user.username;
    resetConsole();
    await loadConsoleData();
    await nextTick();
    inputRef.value?.focus();
  } catch (error) {
    clearAuthToken();
    loginError.value = extractError(error);
  } finally {
    loginLoading.value = false;
  }
}

function onLogout(): void {
  clearAuthToken();
  currentUser.value = null;
  chatId.value = "default-user";
  gatewayPolicies.value = [];
  gatewayAuditLogs.value = [];
  userAccounts.value = [];
  knowledgeDocuments.value = [];
  resetConsole();
}

function resetConsole(): void {
  messages.value = [];
  confirmedTokens.value = [];
  inputMessage.value = "";
}

async function loadConsoleData(): Promise<void> {
  await Promise.all([
    refreshHealth(),
    refreshPolicies(),
    canAudit.value ? refreshAudit() : Promise.resolve(),
    canManageUsers.value ? refreshUsers() : Promise.resolve(),
    canManageKnowledge.value ? refreshKnowledge() : Promise.resolve()
  ]);
}

async function refreshHealth(): Promise<void> {
  if (healthLoading.value) return;
  healthLoading.value = true;
  healthState.value = "checking";
  try {
    await checkHealth();
    healthState.value = "online";
  } catch {
    healthState.value = "offline";
  } finally {
    healthLoading.value = false;
  }
}

async function refreshPolicies(): Promise<void> {
  try {
    gatewayPolicies.value = await listGatewayPolicies();
  } catch (error) {
    appendError(`策略目录加载失败：${extractError(error)}`);
  }
}

async function refreshAudit(): Promise<void> {
  if (!canAudit.value || auditLoading.value) return;
  auditLoading.value = true;
  try {
    gatewayAuditLogs.value = await listGatewayAuditLogs(30);
  } catch (error) {
    appendError(`审计事件加载失败：${extractError(error)}`);
  } finally {
    auditLoading.value = false;
  }
}

async function refreshUsers(): Promise<void> {
  if (!canManageUsers.value || usersLoading.value) return;
  usersLoading.value = true;
  try {
    userAccounts.value = await listUserAccounts();
  } catch (error) {
    appendError(`账号列表加载失败：${extractError(error)}`);
  } finally {
    usersLoading.value = false;
  }
}

async function changeUserAccess(
  userId: string,
  access: { role?: UserRole; enabled?: boolean }
): Promise<void> {
  if (!canManageUsers.value || usersLoading.value) return;
  usersLoading.value = true;
  try {
    const updated = await updateUserAccess(userId, access);
    userAccounts.value = userAccounts.value.map((user) => user.userId === userId ? updated : user);
  } catch (error) {
    appendError(`账号权限更新失败：${extractError(error)}`);
  } finally {
    usersLoading.value = false;
  }
}

async function refreshKnowledge(): Promise<void> {
  if (!canManageKnowledge.value || knowledgeLoading.value) return;
  knowledgeLoading.value = true;
  try {
    knowledgeDocuments.value = (await listDocuments()).documents;
  } catch (error) {
    appendError(`知识库加载失败：${extractError(error)}`);
  } finally {
    knowledgeLoading.value = false;
  }
}

async function addKnowledgeDocument(file: File): Promise<void> {
  if (!canManageKnowledge.value || knowledgeLoading.value) return;
  knowledgeLoading.value = true;
  try {
    await uploadDocument(file);
    knowledgeDocuments.value = (await listDocuments()).documents;
  } catch (error) {
    appendError(`文档上传失败：${extractError(error)}`);
  } finally {
    knowledgeLoading.value = false;
  }
}

async function removeKnowledgeDocument(filename: string): Promise<void> {
  if (!canManageKnowledge.value || knowledgeLoading.value) return;
  knowledgeLoading.value = true;
  try {
    await deleteDocument(filename);
    knowledgeDocuments.value = knowledgeDocuments.value.filter((item) => item !== filename);
  } catch (error) {
    appendError(`文档删除失败：${extractError(error)}`);
  } finally {
    knowledgeLoading.value = false;
  }
}

async function sendMessage(prompt?: string): Promise<void> {
  const message = (prompt ?? inputMessage.value).trim();
  if (!message || busy.value) return;
  inputMessage.value = "";
  messages.value.push({ id: createId(), role: "user", text: message });
  busy.value = true;
  await scrollMessages();
  try {
    const response = await requestGatewayTool(message, chatId.value);
    messages.value.push({ id: createId(), role: "gateway", response });
    if (canAudit.value) await refreshAudit();
  } catch (error) {
    appendError(extractError(error));
  } finally {
    busy.value = false;
    await scrollMessages();
    inputRef.value?.focus();
  }
}

async function confirmExecution(token: string): Promise<void> {
  if (!token || busy.value || confirmedTokens.value.includes(token)) return;
  busy.value = true;
  try {
    const response = await confirmGatewayTool(token, chatId.value);
    confirmedTokens.value.push(token);
    replaceGatewayResponse(token, response);
    if (canAudit.value) await refreshAudit();
  } catch (error) {
    if (axios.isAxiosError(error) && error.response) {
      confirmedTokens.value.push(token);
    }
    appendError(extractError(error));
  } finally {
    busy.value = false;
    await scrollMessages();
  }
}

async function cancelExecution(token: string): Promise<void> {
  if (!token || busy.value || confirmedTokens.value.includes(token)) return;
  busy.value = true;
  try {
    const response = await cancelGatewayTool(token, chatId.value);
    confirmedTokens.value.push(token);
    replaceGatewayResponse(token, response);
    if (canAudit.value) await refreshAudit();
  } catch (error) {
    if (axios.isAxiosError(error) && error.response) {
      confirmedTokens.value.push(token);
    }
    appendError(extractError(error));
  } finally {
    busy.value = false;
    await scrollMessages();
  }
}

function replaceGatewayResponse(token: string, response: GatewayToolResponse): void {
  const index = messages.value.findIndex((message) => message.response?.confirmationToken === token);
  if (index < 0) return;
  messages.value[index] = {
    ...messages.value[index],
    response
  };
}

function isConfirmed(token: string | null): boolean {
  return Boolean(token && confirmedTokens.value.includes(token));
}

function appendError(message: string): void {
  messages.value.push({ id: createId(), role: "error", text: message });
}

async function scrollMessages(): Promise<void> {
  await nextTick();
  const element = messageListRef.value;
  if (element) element.scrollTop = element.scrollHeight;
}

function extractError(error: unknown): string {
  if (axios.isAxiosError(error)) {
    const message = error.response?.data?.message;
    if (typeof message === "string" && message) return message;
    if (error.code === "ECONNABORTED") return "请求超时，请检查后端服务";
    return error.message || "请求失败";
  }
  return error instanceof Error ? error.message : "请求失败";
}

onMounted(async () => {
  if (!getAuthToken()) return;
  try {
    currentUser.value = await getCurrentUser();
    chatId.value = currentUser.value.username;
    await loadConsoleData();
  } catch {
    clearAuthToken();
    currentUser.value = null;
  }
});
</script>

<style scoped>
.gateway-console {
  --canvas: #f3f5f1;
  --surface: #ffffff;
  --ink: #17211b;
  --muted: #66736a;
  --line: #dce2dc;
  --green: #16734a;
  width: 100%;
  height: 100dvh;
  overflow: hidden;
  color: var(--ink);
  background: var(--canvas);
  letter-spacing: 0;
}

button,
input,
textarea {
  letter-spacing: 0;
}

.login-shell {
  display: grid;
  width: 100%;
  min-height: 100%;
  grid-template-columns: minmax(0, 1fr) 440px;
  overflow-y: auto;
  background: #eef1ec;
}

.login-product {
  display: flex;
  align-items: flex-start;
  justify-content: center;
  flex-direction: column;
  min-height: 100dvh;
  padding: 64px max(8vw, 56px);
  color: #f2f6f2;
  background: #1c2922;
}

.product-mark {
  display: grid;
  width: 54px;
  height: 54px;
  place-items: center;
  border: 1px solid #557063;
  border-radius: 8px;
  color: #8bd3a9;
  background: #23362c;
}

.product-kicker {
  margin: 28px 0 0;
  color: #91a69a;
  font-family: "Cascadia Code", Consolas, monospace;
  font-size: 11px;
  font-weight: 700;
}

.login-product h1 {
  margin: 8px 0 0;
  color: #ffffff;
  font-size: 34px;
  font-weight: 650;
  line-height: 1.2;
}

.product-summary {
  margin: 12px 0 0;
  color: #bac8bf;
  font-size: 16px;
}

.login-signals {
  display: grid;
  width: min(660px, 100%);
  grid-template-columns: repeat(3, minmax(0, 1fr));
  margin-top: 60px;
  border-top: 1px solid #3c5146;
  border-bottom: 1px solid #3c5146;
}

.login-signals div {
  min-width: 0;
  padding: 18px 16px 18px 0;
}

.login-signals div + div {
  border-left: 1px solid #3c5146;
  padding-left: 16px;
}

.login-signals strong,
.login-signals span {
  display: block;
}

.login-signals strong {
  color: #90d9af;
  font-family: "Cascadia Code", Consolas, monospace;
  font-size: 12px;
}

.login-signals span {
  margin-top: 7px;
  color: #aebdb4;
  font-size: 12px;
  line-height: 1.5;
}

.login-form {
  align-self: center;
  margin: 42px;
  border: 1px solid #d8ded8;
  border-radius: 8px;
  background: #ffffff;
  padding: 30px;
  box-shadow: 0 18px 44px rgba(34, 48, 39, 0.09);
}

.login-form header > span,
.workspace-header span,
.console-topbar > div > span {
  color: #778279;
  font-family: "Cascadia Code", Consolas, monospace;
  font-size: 10px;
  font-weight: 800;
}

.login-form h2 {
  margin: 7px 0 0;
  color: #1d2821;
  font-size: 22px;
}

.login-form header p {
  margin: 8px 0 24px;
  color: #6b776f;
  font-size: 13px;
  line-height: 1.55;
}

.login-form > label {
  display: block;
  margin-top: 15px;
}

.login-form label > span {
  display: block;
  margin-bottom: 6px;
  color: #4e5b52;
  font-size: 12px;
  font-weight: 700;
}

.login-form input {
  width: 100%;
  height: 42px;
  border: 1px solid #ccd5cd;
  border-radius: 5px;
  outline: none;
  padding: 0 12px;
  color: #1d2821;
  background: #fbfcfb;
}

.login-form input:focus {
  border-color: #39805c;
  box-shadow: 0 0 0 3px rgba(22, 115, 74, 0.11);
}

.login-button {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 8px;
  width: 100%;
  min-height: 42px;
  margin-top: 22px;
  border: 0;
  border-radius: 5px;
  color: #ffffff;
  background: #166a45;
  font-weight: 700;
  cursor: pointer;
}

.login-button:disabled {
  cursor: not-allowed;
  opacity: 0.6;
}

.login-error {
  margin: 10px 0 0;
  color: #ad3636;
  font-size: 12px;
}

.demo-accounts {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  margin-top: 24px;
  border-top: 1px solid #e6eae6;
  padding-top: 17px;
}

.demo-accounts > span {
  color: #7c877f;
  font-size: 11px;
  font-weight: 700;
}

.demo-accounts > div {
  display: inline-flex;
  border: 1px solid #d7ded7;
  border-radius: 5px;
  overflow: hidden;
}

.demo-accounts button {
  min-height: 31px;
  border: 0;
  color: #445249;
  background: #f8faf8;
  padding: 5px 10px;
  font-size: 11px;
  cursor: pointer;
}

.demo-accounts button + button {
  border-left: 1px solid #d7ded7;
}

.console-layout {
  display: grid;
  height: 100%;
  grid-template-columns: 260px minmax(0, 1fr);
}

.console-sidebar {
  display: grid;
  min-height: 0;
  grid-template-rows: auto auto minmax(0, 1fr) auto;
  color: #e7eee9;
  background: #1c2922;
}

.sidebar-brand {
  display: flex;
  align-items: center;
  gap: 10px;
  min-height: 72px;
  border-bottom: 1px solid #33463c;
  padding: 14px 18px;
}

.sidebar-brand > span {
  display: grid;
  width: 36px;
  height: 36px;
  place-items: center;
  border: 1px solid #4e695a;
  border-radius: 6px;
  color: #86d2a5;
  background: #24372d;
}

.sidebar-brand strong,
.sidebar-brand small {
  display: block;
}

.sidebar-brand strong {
  color: #ffffff;
  font-size: 14px;
}

.sidebar-brand small {
  margin-top: 2px;
  color: #8fa197;
  font-family: "Cascadia Code", Consolas, monospace;
  font-size: 9px;
}

.identity-block {
  display: flex;
  align-items: center;
  gap: 10px;
  border-bottom: 1px solid #33463c;
  padding: 16px 18px;
}

.identity-avatar {
  display: grid;
  flex: 0 0 34px;
  width: 34px;
  height: 34px;
  place-items: center;
  border-radius: 50%;
  color: #173122;
  background: #8bd3a9;
  font-size: 13px;
  font-weight: 800;
}

.identity-block strong,
.identity-block span {
  display: block;
}

.identity-block strong {
  font-size: 13px;
}

.identity-block span {
  margin-top: 3px;
  color: #99aaa0;
  font-family: "Cascadia Code", Consolas, monospace;
  font-size: 9px;
}

.scenario-nav {
  padding: 14px 12px 4px;
}

.scenario-stack {
  min-height: 0;
  overflow-y: auto;
  padding-bottom: 14px;
}

.knowledge-nav {
  border-top: 1px solid #33463c;
  margin-top: 10px;
}

.nav-label {
  display: block;
  padding: 0 7px 8px;
  color: #84978c;
  font-size: 10px;
  font-weight: 800;
}

.scenario-nav button {
  display: grid;
  width: 100%;
  min-height: 56px;
  grid-template-columns: 20px minmax(0, 1fr) 15px;
  align-items: center;
  gap: 9px;
  border: 1px solid transparent;
  border-radius: 6px;
  color: #b9c6be;
  background: transparent;
  padding: 9px 8px;
  text-align: left;
  cursor: pointer;
}

.scenario-nav button:hover:not(:disabled) {
  border-color: #41574b;
  color: #ffffff;
  background: #25372e;
}

.scenario-nav button:disabled {
  cursor: not-allowed;
  opacity: 0.55;
}

.scenario-nav strong,
.scenario-nav small {
  display: block;
}

.scenario-nav strong {
  font-size: 12px;
}

.scenario-nav small {
  margin-top: 3px;
  color: #84988d;
  font-family: "Cascadia Code", Consolas, monospace;
  font-size: 9px;
}

.sidebar-footer {
  display: grid;
  grid-template-columns: 1fr auto;
  border-top: 1px solid #33463c;
  padding: 11px 12px;
}

.sidebar-footer a,
.sidebar-footer button {
  display: inline-flex;
  align-items: center;
  gap: 7px;
  min-height: 34px;
  border: 0;
  border-radius: 5px;
  color: #9eb0a6;
  background: transparent;
  padding: 7px 8px;
  font-size: 11px;
  text-decoration: none;
  cursor: pointer;
}

.sidebar-footer a:hover,
.sidebar-footer button:hover {
  color: #ffffff;
  background: #273a30;
}

.console-main {
  display: grid;
  min-width: 0;
  min-height: 0;
  grid-template-rows: 72px 78px minmax(0, 1fr);
  background: #f3f5f1;
}

.console-topbar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 24px;
  border-bottom: 1px solid var(--line);
  background: #ffffff;
  padding: 12px 22px;
}

.console-topbar h2 {
  margin: 3px 0 0;
  font-size: 18px;
}

.service-state {
  display: grid;
  grid-template-columns: 8px auto 34px;
  align-items: center;
  gap: 10px;
}

.service-state > span {
  width: 8px;
  height: 8px;
  border-radius: 50%;
  background: #a7afa9;
}

.service-state > span.online {
  background: #20935d;
  box-shadow: 0 0 0 4px rgba(32, 147, 93, 0.12);
}

.service-state > span.offline {
  background: #c64b4b;
  box-shadow: 0 0 0 4px rgba(198, 75, 75, 0.12);
}

.service-state strong,
.service-state small {
  display: block;
}

.service-state strong {
  color: #334038;
  font-size: 11px;
}

.service-state small {
  margin-top: 2px;
  color: #879188;
  font-size: 9px;
}

.service-state button {
  display: grid;
  width: 32px;
  height: 32px;
  place-items: center;
  border: 1px solid #d5ddd6;
  border-radius: 5px;
  color: #506057;
  background: #ffffff;
  cursor: pointer;
}

.mobile-logout {
  display: none;
  width: 32px;
  height: 32px;
  place-items: center;
  border: 1px solid #d5ddd6;
  border-radius: 5px;
  color: #506057;
  background: #ffffff;
  cursor: pointer;
}

.spinning {
  animation: spin 0.8s linear infinite;
}

@keyframes spin {
  to {
    transform: rotate(360deg);
  }
}

.policy-flow {
  display: grid;
  grid-template-columns: repeat(5, minmax(0, 1fr));
  border-bottom: 1px solid var(--line);
  background: #f8faf7;
  padding: 13px 20px;
  scrollbar-color: #aeb8b0 transparent;
  scrollbar-width: thin;
}

.policy-flow::-webkit-scrollbar {
  height: 4px;
}

.policy-flow::-webkit-scrollbar-thumb {
  background: #aeb8b0;
}

.policy-flow article {
  position: relative;
  display: flex;
  align-items: center;
  min-width: 0;
  gap: 9px;
  padding-right: 22px;
}

.step-icon {
  display: grid;
  flex: 0 0 32px;
  width: 32px;
  height: 32px;
  place-items: center;
  border: 1px solid #cfe0d4;
  border-radius: 50%;
  color: #16734a;
  background: #edf5ef;
}

.policy-flow small,
.policy-flow strong {
  display: block;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.policy-flow small {
  color: #819087;
  font-family: "Cascadia Code", Consolas, monospace;
  font-size: 8px;
}

.policy-flow strong {
  margin-top: 2px;
  color: #36433b;
  font-size: 11px;
}

.step-arrow {
  position: absolute;
  right: 8px;
  color: #aeb8b0;
}

.workspace-grid {
  display: grid;
  min-width: 0;
  min-height: 0;
  grid-template-columns: minmax(460px, 1fr) 380px;
  margin: 16px;
  border: 1px solid var(--line);
  border-radius: 8px;
  overflow: hidden;
  background: #ffffff;
  box-shadow: 0 8px 24px rgba(37, 52, 42, 0.05);
}

.chat-workspace {
  display: grid;
  min-width: 0;
  min-height: 0;
  grid-template-rows: 66px minmax(0, 1fr) auto;
  background: #ffffff;
}

.workspace-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
  border-bottom: 1px solid #e1e6e1;
  padding: 13px 18px;
}

.workspace-header strong {
  display: block;
  margin-top: 3px;
  font-size: 14px;
}

.session-chip {
  overflow: hidden;
  max-width: 160px;
  border-radius: 4px;
  padding: 5px 8px;
  color: #526057;
  background: #edf1ed;
  font-family: "Cascadia Code", Consolas, monospace;
  font-size: 9px;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.message-list {
  display: flex;
  min-height: 0;
  flex-direction: column;
  gap: 14px;
  overflow-y: auto;
  background: #fbfcfa;
  padding: 18px;
  scrollbar-color: #bdc7be transparent;
  scrollbar-width: thin;
}

.system-message,
.error-message,
.processing-row {
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: 11px;
}

.system-message {
  align-self: center;
  color: #657269;
  background: #eef2ee;
  padding: 7px 10px;
}

.user-message {
  align-self: flex-end;
  width: min(560px, 86%);
  border-radius: 6px 6px 2px 6px;
  color: #ffffff;
  background: #28543d;
  padding: 12px 14px;
}

.user-message span {
  display: block;
  color: #a9c9b7;
  font-family: "Cascadia Code", Consolas, monospace;
  font-size: 9px;
  font-weight: 700;
}

.user-message p,
.error-message p,
.processing-row p {
  margin: 0;
}

.user-message p {
  margin-top: 5px;
  font-size: 13px;
  line-height: 1.55;
  overflow-wrap: anywhere;
}

.error-message {
  align-self: stretch;
  border: 1px solid #edcaca;
  border-radius: 5px;
  color: #9d3333;
  background: #fff4f4;
  padding: 10px 12px;
}

.processing-row {
  color: #718078;
}

.processing-row > span {
  width: 8px;
  height: 8px;
  border-radius: 50%;
  background: #2b8558;
  animation: pulse 1.1s ease-in-out infinite;
}

@keyframes pulse {
  50% {
    opacity: 0.35;
    transform: scale(0.75);
  }
}

.request-composer {
  border-top: 1px solid #dce2dc;
  background: #ffffff;
  padding: 12px 14px 10px;
}

.request-composer textarea {
  display: block;
  width: 100%;
  min-height: 52px;
  max-height: 120px;
  resize: vertical;
  border: 0;
  outline: 0;
  color: #263129;
  background: transparent;
  font-size: 13px;
  line-height: 1.55;
}

.request-composer textarea::placeholder {
  color: #9aa39c;
}

.composer-footer {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  margin-top: 7px;
}

.composer-footer span {
  color: #929c94;
  font-family: "Cascadia Code", Consolas, monospace;
  font-size: 9px;
}

.composer-footer button {
  display: grid;
  width: 38px;
  height: 38px;
  place-items: center;
  border: 0;
  border-radius: 5px;
  color: #ffffff;
  background: #166a45;
  cursor: pointer;
}

.composer-footer button:disabled {
  cursor: not-allowed;
  opacity: 0.42;
}

@media (max-width: 1080px) {
  .gateway-console {
    overflow-y: auto;
  }

  .console-layout {
    height: auto;
    min-height: 100dvh;
    grid-template-columns: 220px minmax(0, 1fr);
  }

  .console-main {
    min-height: 100dvh;
    grid-template-rows: 72px auto auto;
  }

  .policy-flow {
    overflow-x: auto;
    grid-template-columns: repeat(5, minmax(150px, 1fr));
  }

  .workspace-grid {
    grid-template-columns: 1fr;
    overflow: visible;
  }

  .chat-workspace {
    min-height: 680px;
  }
}

@media (max-width: 760px) {
  .login-shell {
    display: block;
  }

  .login-product {
    min-height: 330px;
    padding: 36px 24px;
  }

  .login-product h1 {
    font-size: 28px;
  }

  .login-signals {
    margin-top: 32px;
  }

  .login-form {
    margin: 18px;
    padding: 24px;
  }

  .console-layout {
    display: block;
  }

  .console-sidebar {
    display: grid;
    grid-template-columns: 1fr auto;
    grid-template-rows: auto auto;
  }

  .sidebar-brand {
    min-height: 62px;
  }

  .identity-block {
    border-bottom: 1px solid #33463c;
  }

  .scenario-nav {
    display: grid;
    grid-column: 1 / -1;
    grid-template-columns: repeat(2, minmax(0, 1fr));
    overflow: visible;
    padding: 10px;
  }

  .nav-label {
    display: none;
  }

  .scenario-nav button {
    min-height: 50px;
  }

  .sidebar-footer {
    display: none;
  }

  .console-topbar {
    min-height: 68px;
    padding: 10px 14px;
  }

  .mobile-logout {
    display: grid;
  }

  .service-state small {
    display: none;
  }

  .workspace-grid {
    margin: 10px;
  }

  .chat-workspace {
    min-height: 500px;
  }
}

@media (max-width: 520px) {
  .login-signals {
    grid-template-columns: 1fr;
  }

  .login-signals div + div {
    border-top: 1px solid #3c5146;
    border-left: 0;
    padding-left: 0;
  }

  .console-sidebar {
    display: block;
  }

  .identity-block {
    display: none;
  }

  .scenario-nav button {
    grid-template-columns: 18px minmax(0, 1fr);
  }

  .scenario-nav button > svg:last-child {
    display: none;
  }

  .console-topbar > div:first-child span {
    display: none;
  }

  .service-state > div {
    display: none;
  }

  .service-state {
    grid-template-columns: 8px 34px;
  }

  .workspace-grid {
    min-width: 0;
  }
}
</style>

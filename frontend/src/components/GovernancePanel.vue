<template>
  <section class="governance-panel">
    <header class="panel-header">
      <div>
        <span>GOVERNANCE</span>
        <strong>{{ panelTitle }}</strong>
      </div>
      <button
        v-if="activeTab !== 'policies'"
        type="button"
        class="icon-button"
        :disabled="activeLoading"
        :title="activeTab === 'users' ? '刷新账号列表' : activeTab === 'knowledge' ? '刷新知识库' : '刷新审计事件'"
        :aria-label="activeTab === 'users' ? '刷新账号列表' : activeTab === 'knowledge' ? '刷新知识库' : '刷新审计事件'"
        @click="refreshActiveTab"
      >
        <RefreshCw :class="{ spinning: activeLoading }" :size="17" />
      </button>
    </header>

    <div class="panel-tabs" role="tablist" aria-label="治理视图">
      <button
        type="button"
        :class="{ active: activeTab === 'policies' }"
        role="tab"
        :aria-selected="activeTab === 'policies'"
        @click="activeTab = 'policies'"
      >
        <ShieldCheck :size="16" />
        策略目录
      </button>
      <button
        v-if="canAudit"
        type="button"
        :class="{ active: activeTab === 'audit' }"
        role="tab"
        :aria-selected="activeTab === 'audit'"
        @click="activeTab = 'audit'"
      >
        <ScrollText :size="16" />
        审计事件
        <span class="tab-count">{{ audits.length }}</span>
      </button>
      <button
        v-if="canManageUsers"
        type="button"
        :class="{ active: activeTab === 'users' }"
        role="tab"
        :aria-selected="activeTab === 'users'"
        @click="activeTab = 'users'"
      >
        <ShieldCheck :size="16" />
        账号管理
        <span class="tab-count">{{ users.length }}</span>
      </button>
      <button
        v-if="canManageKnowledge"
        type="button"
        :class="{ active: activeTab === 'knowledge' }"
        role="tab"
        :aria-selected="activeTab === 'knowledge'"
        @click="activeTab = 'knowledge'"
      >
        <Database :size="16" />
        知识库
        <span class="tab-count">{{ documents.length }}</span>
      </button>
    </div>

    <div v-if="activeTab === 'policies'" class="panel-scroll policy-list">
      <article v-for="policy in policies" :key="policy.code" class="policy-item">
        <header>
          <div>
            <span>{{ policy.code }}</span>
            <strong>{{ policy.name }}</strong>
          </div>
          <em :class="policy.riskLevel.toLowerCase()">{{ policy.riskLevel }}</em>
        </header>
        <code>{{ policy.tools }}</code>
        <p>{{ policy.rule }}</p>
        <footer>
          <span>{{ policy.decisionFlow }}</span>
          <strong>{{ policy.confirmationRequired ? "REQUIRES CONFIRMATION" : "ENFORCED" }}</strong>
        </footer>
      </article>
      <p v-if="policies.length === 0" class="empty-state">暂无可用策略</p>
    </div>

    <div v-else-if="activeTab === 'audit'" class="panel-scroll audit-list">
      <article v-for="audit in audits" :key="audit.id" class="audit-item">
        <div class="audit-marker" :class="auditTone(audit)">
          <component :is="auditIcon(audit)" :size="15" />
        </div>
        <div class="audit-body">
          <header>
            <strong>{{ audit.gatewayDecision || "TOOL_CALL" }}</strong>
            <time>{{ formatTime(audit.createdAt) }}</time>
          </header>
          <p>{{ audit.toolName }}</p>
          <dl>
            <div>
              <dt>事件</dt>
              <dd>{{ audit.eventType || "BUSINESS_TOOL" }}</dd>
            </div>
            <div>
              <dt>执行</dt>
              <dd>{{ audit.executionStatus || (audit.success ? "SUCCEEDED" : "FAILED") }}</dd>
            </div>
            <div>
              <dt>操作者</dt>
              <dd>{{ audit.actorId }}</dd>
            </div>
            <div>
              <dt>目标</dt>
              <dd class="audit-target">
                <span>{{ audit.targetEmployeeName || audit.targetEmployeeId || "-" }}</span>
                <small v-if="audit.targetEmployeeName && audit.targetEmployeeId">
                  {{ audit.targetEmployeeId }}
                </small>
              </dd>
            </div>
          </dl>
          <p v-if="audit.reason" class="audit-reason">{{ audit.reason }}</p>
          <code v-if="audit.traceId" :title="audit.traceId">{{ shortTrace(audit.traceId) }}</code>
        </div>
      </article>
      <p v-if="!loading && audits.length === 0" class="empty-state">暂无网关审计事件</p>
    </div>

    <div v-else-if="activeTab === 'users'" class="panel-scroll user-list">
      <article v-for="user in users" :key="user.userId" class="user-item">
        <header>
          <div>
            <strong>{{ user.displayName }}</strong>
            <span>{{ user.username }} · {{ user.employeeId || "未绑定员工" }}</span>
          </div>
          <em :class="{ disabled: !user.enabled }">{{ user.enabled ? "ENABLED" : "DISABLED" }}</em>
        </header>
        <div class="access-controls">
          <label>
            <span>角色</span>
            <select
              :value="user.role"
              :disabled="usersLoading || user.userId === currentUserId"
              @change="changeRole(user, $event)"
            >
              <option value="EMPLOYEE">员工</option>
              <option value="HR">HR</option>
              <option value="ADMIN">管理员</option>
            </select>
          </label>
          <label class="enabled-control">
            <span>启用账号</span>
            <input
              type="checkbox"
              :checked="user.enabled"
              :disabled="usersLoading || user.userId === currentUserId"
              @change="changeEnabled(user, $event)"
            />
          </label>
        </div>
        <p v-if="user.userId === currentUserId" class="current-user-note">当前管理员账号由后端保护，不允许自降权或自禁用。</p>
      </article>
      <p v-if="!usersLoading && users.length === 0" class="empty-state">暂无系统账号</p>
    </div>

    <div v-else class="panel-scroll knowledge-manager">
      <input
        ref="fileInputRef"
        class="visually-hidden"
        type="file"
        accept=".txt,.md,.pdf,.doc,.docx"
        @change="selectDocument"
      />
      <button type="button" class="upload-button" :disabled="knowledgeLoading" @click="fileInputRef?.click()">
        <Upload :size="16" />
        上传企业知识文档
      </button>
      <article v-for="document in documents" :key="document" class="document-item">
        <div>
          <Database :size="15" />
          <span :title="document">{{ document }}</span>
        </div>
        <button
          type="button"
          :disabled="knowledgeLoading"
          title="删除文档"
          aria-label="删除文档"
          @click="removeDocument(document)"
        >
          <Trash2 :size="15" />
        </button>
      </article>
      <p v-if="!knowledgeLoading && documents.length === 0" class="empty-state">知识库中暂无文档</p>
    </div>
  </section>
</template>

<script setup lang="ts">
import { computed, ref, type Component } from "vue";
import { CircleCheck, CircleX, Clock3, Database, RefreshCw, ScrollText, ShieldCheck, ShieldX, Trash2, Upload } from "@lucide/vue";
import type { GatewayAuditLog, GatewayPolicyCard, UserAccount, UserRole } from "../types/enterprise";

const props = defineProps<{
  policies: GatewayPolicyCard[];
  audits: GatewayAuditLog[];
  canAudit: boolean;
  loading: boolean;
  users: UserAccount[];
  canManageUsers: boolean;
  usersLoading: boolean;
  currentUserId: string;
  documents: string[];
  canManageKnowledge: boolean;
  knowledgeLoading: boolean;
}>();

const emit = defineEmits<{
  refresh: [];
  "refresh-users": [];
  "update-user": [userId: string, access: { role?: UserRole; enabled?: boolean }];
  "refresh-knowledge": [];
  "upload-document": [file: File];
  "delete-document": [filename: string];
}>();

const activeTab = ref<"policies" | "audit" | "users" | "knowledge">("policies");
const fileInputRef = ref<HTMLInputElement | null>(null);
const activeLoading = computed(() => {
  if (activeTab.value === "users") return props.usersLoading;
  if (activeTab.value === "knowledge") return props.knowledgeLoading;
  return props.loading;
});
const panelTitle = computed(() => {
  if (activeTab.value === "users") return "系统账号管理";
  if (activeTab.value === "knowledge") return "企业知识库管理";
  return "策略与审计";
});

function refreshActiveTab(): void {
  if (activeTab.value === "users") {
    emit("refresh-users");
    return;
  }
  if (activeTab.value === "knowledge") {
    emit("refresh-knowledge");
    return;
  }
  emit("refresh");
}

function selectDocument(event: Event): void {
  const input = event.target as HTMLInputElement;
  const file = input.files?.[0];
  if (file) emit("upload-document", file);
  input.value = "";
}

function removeDocument(filename: string): void {
  if (window.confirm(`确认从知识库删除 ${filename}？`)) {
    emit("delete-document", filename);
  }
}

function changeRole(user: UserAccount, event: Event): void {
  const role = (event.target as HTMLSelectElement).value as UserRole;
  if (role !== user.role) emit("update-user", user.userId, { role });
}

function changeEnabled(user: UserAccount, event: Event): void {
  const enabled = (event.target as HTMLInputElement).checked;
  if (enabled !== user.enabled) emit("update-user", user.userId, { enabled });
}

function auditTone(audit: GatewayAuditLog): string {
  if (audit.gatewayDecision === "DENY" || audit.executionStatus === "FAILED") return "danger";
  if (audit.gatewayDecision === "NEED_CONFIRMATION" || audit.executionStatus === "PENDING_CONFIRMATION") {
    return "warning";
  }
  return "success";
}

function auditIcon(audit: GatewayAuditLog): Component {
  if (audit.gatewayDecision === "DENY") return ShieldX;
  if (audit.executionStatus === "FAILED") return CircleX;
  if (audit.gatewayDecision === "NEED_CONFIRMATION") return Clock3;
  return CircleCheck;
}

function shortTrace(traceId: string): string {
  return traceId.length <= 18 ? traceId : `${traceId.slice(0, 8)}...${traceId.slice(-6)}`;
}

function formatTime(value: string): string {
  const date = new Date(value);
  if (Number.isNaN(date.getTime())) return value;
  return date.toLocaleString("zh-CN", {
    month: "2-digit",
    day: "2-digit",
    hour: "2-digit",
    minute: "2-digit",
    second: "2-digit",
    hour12: false
  });
}
</script>

<style scoped>
.governance-panel {
  display: grid;
  min-width: 0;
  min-height: 0;
  grid-template-rows: auto auto minmax(0, 1fr);
  border-left: 1px solid #dce2dc;
  background: #f8faf7;
}

.panel-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  min-height: 66px;
  padding: 14px 18px 10px;
}

.panel-header span {
  display: block;
  color: #778279;
  font-size: 10px;
  font-weight: 800;
}

.panel-header strong {
  display: block;
  margin-top: 2px;
  color: #17211b;
  font-size: 15px;
}

.icon-button {
  display: grid;
  width: 34px;
  height: 34px;
  place-items: center;
  border: 1px solid #d6ddd6;
  border-radius: 5px;
  color: #405047;
  background: #ffffff;
  cursor: pointer;
}

.icon-button:disabled {
  cursor: not-allowed;
  opacity: 0.55;
}

.spinning {
  animation: spin 0.8s linear infinite;
}

@keyframes spin {
  to {
    transform: rotate(360deg);
  }
}

.panel-tabs {
  display: grid;
  grid-auto-columns: 1fr;
  grid-auto-flow: column;
  min-height: 42px;
  border-top: 1px solid #e1e6e1;
  border-bottom: 1px solid #dce2dc;
  padding: 0 12px;
}

.panel-tabs button {
  position: relative;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 7px;
  border: 0;
  color: #69756d;
  background: transparent;
  font-size: 12px;
  font-weight: 700;
  cursor: pointer;
}

.panel-tabs button::after {
  position: absolute;
  right: 10px;
  bottom: -1px;
  left: 10px;
  height: 2px;
  content: "";
  background: transparent;
}

.panel-tabs button.active {
  color: #155f3e;
}

.panel-tabs button.active::after {
  background: #16734a;
}

.tab-count {
  min-width: 18px;
  border-radius: 9px;
  padding: 1px 5px;
  color: #526057;
  background: #e6eae6;
  font-size: 10px;
}

.panel-scroll {
  min-height: 0;
  overflow-y: auto;
  padding: 14px;
  scrollbar-color: #bdc7be transparent;
  scrollbar-width: thin;
}

.policy-list,
.audit-list,
.user-list {
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.user-item {
  border: 1px solid #dce2dc;
  border-radius: 6px;
  background: #ffffff;
  padding: 13px;
}

.user-item header {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 10px;
}

.user-item header strong,
.user-item header span {
  display: block;
}

.user-item header strong {
  color: #27342c;
  font-size: 13px;
}

.user-item header span {
  margin-top: 3px;
  color: #7a857d;
  font-family: "Cascadia Code", Consolas, monospace;
  font-size: 9px;
}

.user-item header em {
  border-radius: 3px;
  padding: 3px 6px;
  color: #16603f;
  background: #e8f3eb;
  font-size: 9px;
  font-style: normal;
  font-weight: 800;
}

.user-item header em.disabled {
  color: #8a3b3b;
  background: #f8e8e8;
}

.access-controls {
  display: grid;
  grid-template-columns: minmax(0, 1fr) auto;
  align-items: end;
  gap: 12px;
  margin-top: 12px;
  border-top: 1px solid #edf0ed;
  padding-top: 11px;
}

.access-controls label > span {
  display: block;
  margin-bottom: 5px;
  color: #657169;
  font-size: 10px;
  font-weight: 700;
}

.access-controls select {
  width: 100%;
  height: 32px;
  border: 1px solid #ccd5cd;
  border-radius: 4px;
  color: #334038;
  background: #ffffff;
  padding: 0 7px;
  font-size: 11px;
}

.enabled-control {
  display: flex;
  min-height: 32px;
  align-items: center;
  gap: 7px;
}

.enabled-control > span {
  margin: 0;
}

.enabled-control input {
  width: 17px;
  height: 17px;
  accent-color: #16734a;
}

.access-controls select:disabled,
.enabled-control input:disabled {
  cursor: not-allowed;
  opacity: 0.58;
}

.current-user-note {
  margin: 9px 0 0;
  color: #7a6750;
  font-size: 10px;
  line-height: 1.45;
}

.knowledge-manager {
  display: flex;
  flex-direction: column;
  gap: 9px;
}

.visually-hidden {
  position: absolute;
  width: 1px;
  height: 1px;
  overflow: hidden;
  clip: rect(0 0 0 0);
  clip-path: inset(50%);
  white-space: nowrap;
}

.upload-button {
  display: inline-flex;
  min-height: 38px;
  align-items: center;
  justify-content: center;
  gap: 8px;
  border: 1px solid #16734a;
  border-radius: 5px;
  color: #ffffff;
  background: #16734a;
  font-size: 11px;
  font-weight: 700;
  cursor: pointer;
}

.document-item {
  display: grid;
  min-width: 0;
  grid-template-columns: minmax(0, 1fr) 32px;
  align-items: center;
  gap: 8px;
  border: 1px solid #dce2dc;
  border-radius: 5px;
  background: #ffffff;
  padding: 9px 8px 9px 11px;
}

.document-item > div {
  display: flex;
  min-width: 0;
  align-items: center;
  gap: 8px;
  color: #3f4d44;
}

.document-item span {
  overflow: hidden;
  font-size: 11px;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.document-item button {
  display: grid;
  width: 30px;
  height: 30px;
  place-items: center;
  border: 0;
  border-radius: 4px;
  color: #a13d3d;
  background: transparent;
  cursor: pointer;
}

.document-item button:hover:not(:disabled) {
  background: #f8e8e8;
}

.upload-button:disabled,
.document-item button:disabled {
  cursor: not-allowed;
  opacity: 0.55;
}

.policy-item {
  border: 1px solid #dce2dc;
  border-radius: 6px;
  background: #ffffff;
  padding: 13px;
}

.policy-item header,
.policy-item footer,
.audit-body header {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 10px;
}

.policy-item header span {
  display: block;
  color: #7b867e;
  font-family: "Cascadia Code", Consolas, monospace;
  font-size: 10px;
}

.policy-item header strong {
  display: block;
  margin-top: 3px;
  color: #243028;
  font-size: 13px;
}

.policy-item em {
  border-radius: 3px;
  padding: 3px 6px;
  color: #16603f;
  background: #e8f3eb;
  font-size: 10px;
  font-style: normal;
  font-weight: 800;
}

.policy-item em.medium {
  color: #81500e;
  background: #fff0d5;
}

.policy-item em.high {
  color: #a12f2f;
  background: #fbe8e8;
}

.policy-item > code {
  display: block;
  margin-top: 10px;
  color: #176641;
  font-family: "Cascadia Code", Consolas, monospace;
  font-size: 11px;
  overflow-wrap: anywhere;
}

.policy-item p {
  margin: 8px 0 0;
  color: #58655c;
  font-size: 12px;
  line-height: 1.55;
}

.policy-item footer {
  align-items: center;
  margin-top: 10px;
  border-top: 1px solid #edf0ed;
  padding-top: 9px;
}

.policy-item footer span,
.policy-item footer strong {
  font-size: 9px;
  line-height: 1.4;
}

.policy-item footer span {
  color: #66736a;
  font-family: "Cascadia Code", Consolas, monospace;
}

.policy-item footer strong {
  color: #3f4d44;
  text-align: right;
}

.audit-item {
  display: grid;
  grid-template-columns: 26px minmax(0, 1fr);
  gap: 9px;
  border-bottom: 1px solid #e0e5e0;
  padding: 5px 1px 13px;
}

.audit-marker {
  display: grid;
  width: 26px;
  height: 26px;
  place-items: center;
  border-radius: 50%;
  color: #16734a;
  background: #e8f3eb;
}

.audit-marker.warning {
  color: #946014;
  background: #fff0d7;
}

.audit-marker.danger {
  color: #ad3636;
  background: #f9e8e8;
}

.audit-body {
  min-width: 0;
}

.audit-body header strong {
  color: #29352d;
  font-family: "Cascadia Code", Consolas, monospace;
  font-size: 11px;
}

.audit-body time {
  color: #879188;
  font-size: 10px;
  white-space: nowrap;
}

.audit-body > p {
  overflow: hidden;
  margin: 4px 0 0;
  color: #4e5b52;
  font-family: "Cascadia Code", Consolas, monospace;
  font-size: 11px;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.audit-body dl {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 5px 10px;
  margin: 9px 0 0;
}

.audit-body dl div {
  min-width: 0;
}

.audit-body dt {
  color: #89928b;
  font-size: 9px;
}

.audit-body dd {
  overflow: hidden;
  margin: 2px 0 0;
  color: #3f4d44;
  font-size: 10px;
  font-weight: 700;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.audit-target span,
.audit-target small {
  display: block;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.audit-target small {
  margin-top: 1px;
  color: #89928b;
  font-size: 9px;
  font-weight: 600;
}

.audit-body .audit-reason {
  margin-top: 8px;
  color: #6a756d;
  font-family: inherit;
  font-size: 10px;
  line-height: 1.45;
  text-overflow: initial;
  white-space: normal;
}

.audit-body > code {
  display: inline-block;
  margin-top: 7px;
  color: #6f7b73;
  font-family: "Cascadia Code", Consolas, monospace;
  font-size: 9px;
}

.empty-state {
  margin: auto;
  padding: 32px 12px;
  color: #849087;
  font-size: 12px;
  text-align: center;
}

@media (max-width: 1080px) {
  .governance-panel {
    min-height: 480px;
    border-top: 1px solid #dce2dc;
    border-left: 0;
  }
}
</style>

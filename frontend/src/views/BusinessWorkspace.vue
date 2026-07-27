<template>
  <div class="workspace-shell">
    <section v-if="!currentUser" class="auth-gate">
      <div class="auth-card">
        <h1>业务后台</h1>
        <p>请先在治理控制台登录后再进入业务后台。</p>
        <RouterLink class="primary-link" to="/">前往治理控制台登录</RouterLink>
      </div>
    </section>

    <template v-else>
      <header class="workspace-header">
        <div class="header-left">
          <RouterLink class="back-link" to="/" title="返回治理控制台">
            <ArrowLeft :size="18" />
            <span>治理控制台</span>
          </RouterLink>
          <div class="header-title">
            <h1>企业业务后台</h1>
            <p>审批、员工档案、员工自助与服务工单，均写入 MySQL 并接受权限校验。</p>
          </div>
        </div>
        <div class="header-right">
          <div class="user-chip">
            <UserRound :size="16" />
            <span>{{ currentUser.displayName }}</span>
            <em>{{ roleLabel(currentUser.role) }}</em>
          </div>
          <button class="ghost-btn" @click="onLogout">
            <LogOut :size="16" />
            退出
          </button>
        </div>
      </header>

      <nav class="workspace-tabs">
        <button
          v-for="tab in visibleTabs"
          :key="tab.key"
          :class="['tab-btn', { active: activeTab === tab.key }]"
          @click="switchTab(tab.key)"
        >
          <component :is="tab.icon" :size="16" />
          {{ tab.label }}
        </button>
      </nav>

      <main class="workspace-main">
        <!-- ============ 管理员入口 ============ -->
        <section v-if="activeTab === 'admin'" class="panel admin-home">
          <header class="section-heading">
            <div>
              <span>ADMIN CONTROL</span>
              <h2>系统管理入口</h2>
              <p>管理员负责系统治理，不直接读取员工档案或处理业务审批。</p>
            </div>
            <RouterLink class="primary-link compact" to="/">
              返回治理控制台
              <ArrowRight :size="16" />
            </RouterLink>
          </header>

          <div class="admin-capabilities">
            <article>
              <ShieldCheck :size="20" />
              <div><strong>账号与角色</strong><span>启停账号并调整角色权限</span></div>
            </article>
            <article>
              <Database :size="20" />
              <div><strong>企业知识库</strong><span>上传、删除并重载知识文档</span></div>
            </article>
            <article>
              <ScrollText :size="20" />
              <div><strong>全局审计</strong><span>按治理链路查看决策与执行事件</span></div>
            </article>
          </div>

          <div class="access-boundary">
            <ShieldAlert :size="18" />
            <p><strong>职责分离已启用</strong><span>员工目录和审批中心由 HR 角色负责，管理员不会自动继承员工敏感数据权限。</span></p>
          </div>
        </section>

        <!-- ============ 审批中心 ============ -->
        <section v-else-if="activeTab === 'approval'" class="panel">
          <div class="panel-toolbar">
            <div class="filters">
              <select v-model="approvalType" @change="loadApprovals">
                <option value="all">全部类型</option>
                <option value="leave">请假</option>
                <option value="reimbursement">报销</option>
              </select>
              <select v-model="approvalStatus" @change="loadApprovals">
                <option value="PENDING">待审批</option>
                <option value="APPROVED">已通过</option>
                <option value="REJECTED">已驳回</option>
                <option value="all">全部状态</option>
              </select>
            </div>
            <div class="stat-row">
              <span class="stat pending">待审批 {{ approvalStats.pending }}</span>
              <span class="stat approved">已通过 {{ approvalStats.approved }}</span>
              <span class="stat rejected">已驳回 {{ approvalStats.rejected }}</span>
              <button class="ghost-btn" :disabled="approvalLoading" @click="loadApprovals">
                <RefreshCw :size="15" :class="{ spin: approvalLoading }" />
                刷新
              </button>
            </div>
          </div>

          <p v-if="approvalMessage" :class="['inline-message', approvalMessageType]">{{ approvalMessage }}</p>

          <div class="split">
            <ul class="record-list">
              <li v-if="!approvalLoading && approvals.length === 0" class="empty">当前筛选条件下没有申请。</li>
              <li
                v-for="app in approvals"
                :key="`${app.type}-${app.applicationId}`"
                :class="['record-item', { active: isSelected(app) }]"
                @click="selectedApproval = app"
              >
                <div class="record-head">
                  <strong>{{ app.employeeName }}</strong>
                  <span :class="['badge', statusTone(app.status)]">{{ statusLabel(app.status) }}</span>
                </div>
                <div class="record-meta">
                  <span class="tag">{{ typeLabel(app.type) }}</span>
                  <span>{{ approvalSummary(app) }}</span>
                </div>
              </li>
            </ul>

            <aside v-if="selectedApproval" class="detail-card">
              <header class="detail-head">
                <div>
                  <h3>{{ selectedApproval.employeeName }}（{{ selectedApproval.employeeId }}）</h3>
                  <p>{{ selectedApproval.department }} · {{ typeLabel(selectedApproval.type) }}申请</p>
                </div>
                <span :class="['badge', statusTone(selectedApproval.status)]">
                  {{ statusLabel(selectedApproval.status) }}
                </span>
              </header>
              <dl class="detail-grid">
                <div><dt>申请编号</dt><dd>{{ selectedApproval.applicationId }}</dd></div>
                <div><dt>类型</dt><dd>{{ selectedApproval.applicationType }}</dd></div>
                <div v-if="selectedApproval.type === 'leave'"><dt>日期</dt><dd>{{ selectedApproval.startDate }} 至 {{ selectedApproval.endDate }}</dd></div>
                <div v-if="selectedApproval.type === 'leave'"><dt>天数</dt><dd>{{ selectedApproval.days ?? 0 }} 天</dd></div>
                <div v-if="selectedApproval.type === 'reimbursement'"><dt>金额</dt><dd>{{ Number(selectedApproval.amount ?? 0).toFixed(2) }} 元</dd></div>
                <div><dt>申请日期</dt><dd>{{ selectedApproval.applyDate }}</dd></div>
                <div class="full"><dt>说明</dt><dd>{{ selectedApproval.description || "—" }}</dd></div>
                <div v-if="selectedApproval.reviewComment" class="full"><dt>审批意见</dt><dd>{{ selectedApproval.reviewComment }}</dd></div>
              </dl>
              <div v-if="selectedApproval.status === 'PENDING'" class="detail-actions">
                <button class="primary-btn" @click="openReview(selectedApproval, 'APPROVED')">通过</button>
                <button class="danger-btn" @click="openReview(selectedApproval, 'REJECTED')">驳回</button>
              </div>
            </aside>
          </div>
        </section>

        <!-- ============ 员工目录 ============ -->
        <section v-else-if="activeTab === 'directory'" class="panel">
          <div class="directory-heading">
            <div>
              <h2>员工目录</h2>
              <p>选择员工后查看档案、假期余额与业务申请。</p>
            </div>
          </div>

          <p v-if="employeeMessage" class="inline-message error">{{ employeeMessage }}</p>

          <div class="directory-layout">
            <EmployeeDirectoryPicker
              :employees="employees"
              :departments="departments"
              :selected-employee-id="selectedEmployeeId"
              :search="employeeSearch"
              :department="departmentFilter"
              :loading="employeeLoading"
              @update:search="employeeSearch = $event"
              @update:department="departmentFilter = $event"
              @refresh="loadDirectory"
              @select="selectEmployee"
            />
            <aside class="employee-detail-pane">
              <div v-if="employeeLoading && !overview?.employee" class="detail-loading">正在加载员工档案…</div>
              <EmployeeOverviewCard v-else-if="overview?.employee" :overview="overview" />
              <p v-else class="empty detail-empty">选择一位员工查看详细资料。</p>
            </aside>
          </div>
        </section>

        <!-- ============ 员工自助 ============ -->
        <section v-else-if="activeTab === 'self'" class="panel">
          <div class="personal-heading">
            <div>
              <span>EMPLOYEE SELF-SERVICE</span>
              <h2>个人档案与申请</h2>
              <p>查看本人档案、假期余额和申请进度，或直接发起请假。</p>
            </div>
            <button class="primary-btn" @click="openLeaveDialog">发起请假申请</button>
          </div>
          <p v-if="employeeMessage" class="inline-message error">{{ employeeMessage }}</p>
          <EmployeeOverviewCard v-if="overview?.employee" :overview="overview" wide />
          <p v-else-if="!employeeLoading" class="empty">当前账号未绑定员工档案。</p>
        </section>

        <!-- ============ 服务工单 ============ -->
        <section v-else class="panel">
          <div class="ticket-heading">
            <div>
              <span>SERVICE DESK</span>
              <h2>服务工单</h2>
            </div>
            <ol class="ticket-steps" aria-label="工单进度">
              <li :class="{ active: !draft }"><span>1</span>描述诉求</li>
              <li :class="{ active: draft && draft.status !== 'SUBMITTED' }"><span>2</span>确认草稿</li>
              <li :class="{ active: draft?.status === 'SUBMITTED' }"><span>3</span>提交完成</li>
            </ol>
          </div>

          <div class="ticket-compose">
            <label for="ticket-description">诉求描述</label>
            <textarea
              id="ticket-description"
              v-model="ticketInput"
              rows="4"
              maxlength="2000"
              placeholder="请说明遇到的问题、期望结果和时间要求，例如：办公键盘失灵，希望本周内更换一台。"
              @keydown.ctrl.enter="createDraft"
            ></textarea>
            <div class="compose-footer">
              <span>{{ ticketInput.length }} / 2000</span>
              <button class="primary-btn" :disabled="ticketLoading || !ticketInput.trim()" @click="createDraft">
                {{ ticketLoading ? "整理中…" : draft ? "重新生成草稿" : "生成工单草稿" }}
              </button>
            </div>
          </div>

          <p v-if="ticketMessage" :class="['inline-message', ticketMessageType]">{{ ticketMessage }}</p>

          <article v-if="draft" class="ticket-card">
            <header class="ticket-head">
              <div>
                <span>工单草稿</span>
                <h3>{{ draft.title }}</h3>
                <p>{{ draft.ticketId }} · {{ draft.requirementType }}</p>
              </div>
              <div class="ticket-badges">
                <span class="badge priority">{{ draft.priority }}</span>
                <span :class="['badge', ticketStatusTone(draft.status)]">{{ ticketStatusLabel(draft.status) }}</span>
              </div>
            </header>
            <div class="ticket-review-grid">
              <dl class="ticket-details">
                <div><dt>诉求类型</dt><dd>{{ draft.requirementType }}</dd></div>
                <div><dt>描述</dt><dd>{{ draft.description }}</dd></div>
              </dl>
              <dl class="routing-details">
                <div><dt>受理组</dt><dd>{{ draft.assigneeGroup }}</dd></div>
                <div><dt>响应时限</dt><dd>{{ draft.sla }}</dd></div>
                <div><dt>提出人</dt><dd>{{ draft.employeeName }}</dd></div>
              </dl>
            </div>

            <section v-if="draft.missingFields.length" class="missing-information">
              <header>
                <AlertCircle :size="18" />
                <div>
                  <strong>提交前还需补充信息</strong>
                  <p>{{ draft.missingFields.map(ticketFieldLabel).join("、") }}</p>
                </div>
              </header>
              <textarea
                v-model="ticketSupplement"
                rows="3"
                placeholder="直接补充缺少的信息，系统会合并原诉求并重新整理草稿。"
              ></textarea>
              <button
                class="secondary-btn"
                :disabled="ticketLoading || !ticketSupplement.trim()"
                @click="redraftWithSupplement"
              >
                <RefreshCw :size="15" :class="{ spin: ticketLoading }" />
                合并补充并重新整理
              </button>
            </section>

            <section v-if="draft.actionItems.length" class="handling-plan">
              <strong>受理后处理步骤</strong>
              <ol>
                <li v-for="item in draft.actionItems" :key="item">{{ item }}</li>
              </ol>
            </section>

            <div class="ticket-actions">
              <button
                class="primary-btn"
                :disabled="draft.status !== 'READY_TO_SUBMIT' || ticketSubmitting"
                @click="submitDraft"
              >
                {{ ticketSubmitting ? "提交中…" : "提交服务台" }}
              </button>
              <button class="ghost-btn" :disabled="ticketSubmitting" @click="resetTicket">清空草稿</button>
              <span v-if="draft.status === 'READY_TO_SUBMIT'" class="ready-hint">字段已齐全，可以提交。</span>
            </div>
          </article>
        </section>
      </main>
    </template>

    <!-- ============ 审批弹窗 ============ -->
    <div v-if="reviewTarget" class="dialog-mask" @click.self="closeReview">
      <div class="dialog">
        <h3>{{ reviewDecision === "APPROVED" ? "通过" : "驳回" }}申请</h3>
        <p class="dialog-sub">{{ reviewTarget.employeeName }} · {{ typeLabel(reviewTarget.type) }} · {{ reviewTarget.applicationId }}</p>
        <textarea v-model="reviewComment" rows="3" placeholder="审批意见"></textarea>
        <div class="dialog-actions">
          <button class="ghost-btn" :disabled="reviewSubmitting" @click="closeReview">取消</button>
          <button
            :class="reviewDecision === 'APPROVED' ? 'primary-btn' : 'danger-btn'"
            :disabled="reviewSubmitting || !reviewComment.trim()"
            @click="submitReview"
          >
            {{ reviewSubmitting ? "提交中…" : "确认" }}
          </button>
        </div>
      </div>
    </div>

    <!-- ============ 请假弹窗 ============ -->
    <div v-if="leaveDialog.open" class="dialog-mask" @click.self="closeLeaveDialog">
      <div class="dialog">
        <h3>发起请假申请</h3>
        <p class="dialog-sub">{{ leaveDialog.employeeName }}（{{ leaveForm.employeeId }}）</p>
        <div class="form-grid">
          <label>假期类型
            <select v-model="leaveForm.leaveType">
              <option value="ANNUAL">年假</option>
              <option value="SICK">病假</option>
              <option value="PERSONAL">事假</option>
              <option value="MARRIAGE">婚假</option>
              <option value="MATERNITY">产假</option>
            </select>
          </label>
          <label>开始日期<input v-model="leaveForm.startDate" type="date" /></label>
          <label>结束日期<input v-model="leaveForm.endDate" type="date" /></label>
          <label class="full">请假原因<input v-model="leaveForm.reason" placeholder="简要说明" /></label>
        </div>
        <p v-if="leaveDialog.message" :class="['inline-message', leaveDialog.messageType]">{{ leaveDialog.message }}</p>
        <div class="dialog-actions">
          <button class="ghost-btn" :disabled="leaveDialog.submitting" @click="closeLeaveDialog">取消</button>
          <button class="primary-btn" :disabled="leaveDialog.submitting" @click="submitLeaveForm">
            {{ leaveDialog.submitting ? "提交中…" : "提交申请" }}
          </button>
        </div>
      </div>
    </div>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, ref, type Component } from "vue";
import { RouterLink, useRouter } from "vue-router";
import {
  AlertCircle,
  ArrowLeft,
  ArrowRight,
  ClipboardCheck,
  Database,
  LogOut,
  RefreshCw,
  ScrollText,
  ShieldAlert,
  ShieldCheck,
  Ticket,
  UserRound,
  Users
} from "@lucide/vue";
import EmployeeDirectoryPicker from "../components/EmployeeDirectoryPicker.vue";
import EmployeeOverviewCard from "../components/EmployeeOverviewCard.vue";
import {
  clearAuthToken,
  draftServiceTicket,
  getAuthToken,
  getCurrentUser,
  getEmployeeOverview,
  getMyEmployeeOverview,
  listEmployees,
  listWorkflowApplications,
  reviewLeaveApplication,
  reviewReimbursementApplication,
  submitLeaveApplication,
  submitServiceTicket
} from "../services/enterpriseApi";
import type {
  AccessPermission,
  EmployeeCard,
  EmployeeOverviewResponse,
  ServiceTicketDraft,
  SubmitLeaveRequest,
  UserProfile,
  WorkflowApplication
} from "../types/enterprise";

type TabKey = "admin" | "approval" | "directory" | "self" | "ticket";

const router = useRouter();
const currentUser = ref<UserProfile | null>(null);
const activeTab = ref<TabKey>("ticket");

// 审批
const approvalType = ref<"all" | "leave" | "reimbursement">("all");
const approvalStatus = ref<"all" | "PENDING" | "APPROVED" | "REJECTED">("PENDING");
const approvals = ref<WorkflowApplication[]>([]);
const allApprovals = ref<WorkflowApplication[]>([]);
const selectedApproval = ref<WorkflowApplication | null>(null);
const approvalLoading = ref(false);
const approvalMessage = ref("");
const approvalMessageType = ref<"success" | "error">("success");

// 审批弹窗
const reviewTarget = ref<WorkflowApplication | null>(null);
const reviewDecision = ref<"APPROVED" | "REJECTED">("APPROVED");
const reviewComment = ref("");
const reviewSubmitting = ref(false);

// 员工
const employees = ref<EmployeeCard[]>([]);
const selectedEmployeeId = ref("");
const overview = ref<EmployeeOverviewResponse | null>(null);
const employeeSearch = ref("");
const departmentFilter = ref("all");
const departmentOptions = ref<string[]>([]);
const employeeLoading = ref(false);
const employeeMessage = ref("");

// 请假弹窗
const leaveForm = ref<SubmitLeaveRequest>({
  employeeId: "",
  leaveType: "ANNUAL",
  startDate: "",
  endDate: "",
  reason: "",
  autoApprove: false
});
const leaveDialog = ref({
  open: false,
  employeeName: "",
  submitting: false,
  message: "",
  messageType: "error" as "success" | "error"
});

// 工单
const ticketInput = ref("");
const ticketSupplement = ref("");
const draft = ref<ServiceTicketDraft | null>(null);
const ticketLoading = ref(false);
const ticketSubmitting = ref(false);
const ticketMessage = ref("");
const ticketMessageType = ref<"success" | "error">("success");

const allTabs: { key: TabKey; label: string; icon: Component; permission?: AccessPermission }[] = [
  { key: "admin", label: "管理入口", icon: ShieldCheck, permission: "USER_MANAGE" },
  { key: "approval", label: "审批中心", icon: ClipboardCheck, permission: "WORKFLOW_MANAGE" },
  { key: "directory", label: "员工目录", icon: Users, permission: "EMPLOYEE_DIRECTORY_READ" },
  { key: "self", label: "个人中心", icon: UserRound, permission: "EMPLOYEE_SELF_SERVICE" },
  { key: "ticket", label: "服务工单", icon: Ticket }
];

const visibleTabs = computed(() =>
  allTabs.filter((tab) => !tab.permission || hasPermission(tab.permission))
);

const departments = computed(() => departmentOptions.value);

const approvalStats = computed(() => ({
  pending: allApprovals.value.filter((a) => a.status === "PENDING").length,
  approved: allApprovals.value.filter((a) => a.status === "APPROVED").length,
  rejected: allApprovals.value.filter((a) => a.status === "REJECTED").length
}));

function hasPermission(permission: AccessPermission): boolean {
  return currentUser.value?.permissions?.includes(permission) ?? false;
}

function roleLabel(role: string): string {
  return { EMPLOYEE: "员工", HR: "HR", ADMIN: "管理员" }[role] ?? role;
}

onMounted(async () => {
  if (!getAuthToken()) return;
  try {
    currentUser.value = await getCurrentUser();
    activeTab.value = visibleTabs.value[0]?.key ?? "ticket";
    await enterTab(activeTab.value);
  } catch {
    clearAuthToken();
    currentUser.value = null;
  }
});

function onLogout(): void {
  clearAuthToken();
  currentUser.value = null;
  router.push("/");
}

async function switchTab(key: TabKey): Promise<void> {
  activeTab.value = key;
  await enterTab(key);
}

async function enterTab(key: TabKey): Promise<void> {
  if (key === "approval") await loadApprovals();
  else if (key === "directory") await loadDirectory();
  else if (key === "self") await loadSelfView();
}

// ---------- 审批 ----------
function isSelected(app: WorkflowApplication): boolean {
  return selectedApproval.value?.applicationId === app.applicationId
    && selectedApproval.value?.type === app.type;
}

async function loadApprovals(): Promise<void> {
  approvalLoading.value = true;
  approvalMessage.value = "";
  try {
    const [filtered, all] = await Promise.all([
      listWorkflowApplications(approvalType.value, approvalStatus.value),
      listWorkflowApplications("all", "all")
    ]);
    approvals.value = filtered.applications;
    allApprovals.value = all.applications;
    selectedApproval.value = filtered.applications.find(isSelected) ?? filtered.applications[0] ?? null;
  } catch (error) {
    approvalMessage.value = `审批列表加载失败：${errorText(error)}`;
    approvalMessageType.value = "error";
  } finally {
    approvalLoading.value = false;
  }
}

function openReview(app: WorkflowApplication, decision: "APPROVED" | "REJECTED"): void {
  reviewTarget.value = app;
  reviewDecision.value = decision;
  reviewComment.value = decision === "APPROVED" ? "审批通过" : "";
}

function closeReview(): void {
  if (reviewSubmitting.value) return;
  reviewTarget.value = null;
  reviewComment.value = "";
}

async function submitReview(): Promise<void> {
  const app = reviewTarget.value;
  if (!app || !reviewComment.value.trim()) return;
  reviewSubmitting.value = true;
  try {
    const request = { decision: reviewDecision.value, comment: reviewComment.value };
    const result = app.type === "leave"
      ? await reviewLeaveApplication(app.applicationId, request)
      : await reviewReimbursementApplication(app.applicationId, request);
    approvalMessage.value = result.message;
    approvalMessageType.value = "success";
    reviewTarget.value = null;
    reviewComment.value = "";
    await loadApprovals();
  } catch (error) {
    approvalMessage.value = `审批提交失败：${errorText(error)}`;
    approvalMessageType.value = "error";
  } finally {
    reviewSubmitting.value = false;
  }
}

// ---------- 员工目录 ----------
async function loadDirectory(): Promise<void> {
  employeeLoading.value = true;
  employeeMessage.value = "";
  try {
    const result = await listEmployees(employeeSearch.value, departmentFilter.value);
    employees.value = result.employees;
    departmentOptions.value = [...new Set([
      ...departmentOptions.value,
      ...result.employees.map((employee) => employee.department).filter(Boolean)
    ])].sort();
    const selectedStillVisible = result.employees.some((employee) => employee.employeeId === selectedEmployeeId.value);
    const currentEmployeeVisible = result.employees.some((employee) => employee.employeeId === currentUser.value?.employeeId);
    const target = (selectedStillVisible ? selectedEmployeeId.value : "")
      || (currentEmployeeVisible ? currentUser.value?.employeeId : "")
      || result.employees[0]?.employeeId
      || "";
    if (target) {
      await selectEmployee(target);
    } else {
      selectedEmployeeId.value = "";
      overview.value = null;
    }
  } catch (error) {
    employeeMessage.value = `员工列表加载失败：${errorText(error)}`;
  } finally {
    employeeLoading.value = false;
  }
}

async function selectEmployee(employeeId: string): Promise<void> {
  selectedEmployeeId.value = employeeId;
  try {
    overview.value = await getEmployeeOverview(employeeId);
  } catch (error) {
    employeeMessage.value = `员工详情加载失败：${errorText(error)}`;
  }
}

async function loadSelfView(): Promise<void> {
  employeeLoading.value = true;
  employeeMessage.value = "";
  try {
    overview.value = await getMyEmployeeOverview();
    selectedEmployeeId.value = overview.value.employee?.employeeId ?? "";
  } catch (error) {
    employeeMessage.value = `员工视图加载失败：${errorText(error)}`;
  } finally {
    employeeLoading.value = false;
  }
}

// ---------- 请假 ----------
function openLeaveDialog(): void {
  const employee = overview.value?.employee;
  leaveForm.value = {
    employeeId: employee?.employeeId || currentUser.value?.employeeId || selectedEmployeeId.value || "",
    leaveType: "ANNUAL",
    startDate: "",
    endDate: "",
    reason: "",
    autoApprove: false
  };
  leaveDialog.value = {
    open: true,
    employeeName: employee?.name || currentUser.value?.displayName || "",
    submitting: false,
    message: "",
    messageType: "error"
  };
}

function closeLeaveDialog(): void {
  if (leaveDialog.value.submitting) return;
  leaveDialog.value.open = false;
}

async function submitLeaveForm(): Promise<void> {
  const form = leaveForm.value;
  if (!form.startDate || !form.endDate || !form.reason) {
    leaveDialog.value.message = "请完整填写日期和请假原因。";
    leaveDialog.value.messageType = "error";
    return;
  }
  if (form.startDate > form.endDate) {
    leaveDialog.value.message = "结束日期不能早于开始日期。";
    leaveDialog.value.messageType = "error";
    return;
  }
  leaveDialog.value.submitting = true;
  leaveDialog.value.message = "";
  try {
    const result = await submitLeaveApplication({ ...form });
    leaveDialog.value.message = result.message;
    leaveDialog.value.messageType = result.success ? "success" : "error";
    if (result.success) {
      await refreshAfterLeave();
      setTimeout(() => { leaveDialog.value.open = false; }, 600);
    }
  } catch (error) {
    leaveDialog.value.message = `请假提交失败：${errorText(error)}`;
    leaveDialog.value.messageType = "error";
  } finally {
    leaveDialog.value.submitting = false;
  }
}

async function refreshAfterLeave(): Promise<void> {
  if (activeTab.value === "self") await loadSelfView();
  else if (selectedEmployeeId.value) await selectEmployee(selectedEmployeeId.value);
  if (hasPermission("WORKFLOW_MANAGE")) await loadApprovals();
}

// ---------- 工单 ----------
async function createDraft(): Promise<void> {
  if (!ticketInput.value.trim()) return;
  ticketLoading.value = true;
  ticketMessage.value = "";
  try {
    draft.value = await draftServiceTicket(ticketInput.value.trim());
    ticketSupplement.value = "";
  } catch (error) {
    ticketMessage.value = `工单起草失败：${errorText(error)}`;
    ticketMessageType.value = "error";
  } finally {
    ticketLoading.value = false;
  }
}

async function redraftWithSupplement(): Promise<void> {
  if (!ticketSupplement.value.trim()) return;
  ticketInput.value = `${ticketInput.value.trim()}\n补充信息：${ticketSupplement.value.trim()}`;
  await createDraft();
}

function resetTicket(): void {
  if (ticketSubmitting.value) return;
  ticketInput.value = "";
  ticketSupplement.value = "";
  draft.value = null;
  ticketMessage.value = "";
}

async function submitDraft(): Promise<void> {
  if (!draft.value || draft.value.status !== "READY_TO_SUBMIT") return;
  ticketSubmitting.value = true;
  ticketMessage.value = "";
  try {
    const result = await submitServiceTicket(draft.value);
    draft.value = result.ticket;
    ticketMessage.value = result.message;
    ticketMessageType.value = "success";
  } catch (error) {
    ticketMessage.value = `工单提交失败：${errorText(error)}`;
    ticketMessageType.value = "error";
  } finally {
    ticketSubmitting.value = false;
  }
}

// ---------- 展示辅助 ----------
function typeLabel(type: string): string {
  return type === "leave" ? "请假" : "报销";
}

function statusLabel(status: string): string {
  return { PENDING: "待审批", APPROVED: "已通过", REJECTED: "已驳回" }[status] ?? status;
}

function statusTone(status: string): string {
  return { PENDING: "warning", APPROVED: "success", REJECTED: "danger" }[status] ?? "";
}

function approvalSummary(app: WorkflowApplication): string {
  if (app.type === "leave") {
    return `${app.startDate} 至 ${app.endDate} · ${app.days ?? 0} 天`;
  }
  return `${Number(app.amount ?? 0).toFixed(2)} 元`;
}

function ticketStatusLabel(status: string): string {
  return {
    NEED_MORE_INFO: "待补充信息",
    READY_TO_SUBMIT: "可提交服务台",
    SUBMITTED: "已提交服务台"
  }[status] ?? status;
}

function ticketStatusTone(status: string): string {
  return { NEED_MORE_INFO: "warning", READY_TO_SUBMIT: "info", SUBMITTED: "success" }[status] ?? "";
}

function ticketFieldLabel(field: string): string {
  return {
    requirementType: "诉求类型",
    title: "工单标题",
    description: "诉求描述",
    priority: "紧急程度",
    employeeId: "员工编号",
    department: "所属部门",
    expectedTime: "期望处理时间"
  }[field] ?? field;
}

function errorText(error: unknown): string {
  if (typeof error === "object" && error !== null && "response" in error) {
    const response = (error as { response?: { data?: { message?: string } } }).response;
    if (response?.data?.message) return response.data.message;
  }
  return error instanceof Error ? error.message : "未知错误";
}
</script>

<style scoped>
.workspace-shell {
  min-height: 100vh;
  height: 100%;
  display: flex;
  flex-direction: column;
  background: #f3f5f1;
  color: #17211b;
  overflow-y: auto;
}

.auth-gate {
  flex: 1;
  display: grid;
  place-items: center;
}

.auth-card {
  background: #fff;
  border-radius: 16px;
  padding: 40px 48px;
  text-align: center;
  box-shadow: 0 12px 40px rgba(28, 41, 34, 0.12);
}

.auth-card h1 { margin: 0 0 12px; }
.primary-link {
  display: inline-block;
  margin-top: 16px;
  padding: 10px 20px;
  border-radius: 10px;
  background: #1c6b45;
  color: #fff;
  text-decoration: none;
}

.workspace-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 18px 28px;
  background: #1c2922;
  color: #eef2ee;
  gap: 16px;
  flex-wrap: wrap;
}

.header-left { display: flex; align-items: center; gap: 18px; }
.back-link {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  color: #a6c9b3;
  text-decoration: none;
  font-size: 14px;
  padding: 6px 10px;
  border-radius: 8px;
  background: rgba(255, 255, 255, 0.06);
}
.header-title h1 { margin: 0; font-size: 20px; }
.header-title p { margin: 4px 0 0; font-size: 13px; color: #a9b7ae; max-width: 520px; }
.header-right { display: flex; align-items: center; gap: 12px; }
.user-chip {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  padding: 6px 12px;
  border-radius: 999px;
  background: rgba(255, 255, 255, 0.08);
  font-size: 13px;
}
.user-chip em { font-style: normal; color: #8fd0a6; }

.workspace-tabs {
  display: flex;
  gap: 6px;
  padding: 12px 28px 0;
  background: #fff;
  border-bottom: 1px solid #e3e8e2;
  flex-wrap: wrap;
}
.tab-btn {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  padding: 10px 16px;
  border: none;
  background: transparent;
  color: #5c6a60;
  border-bottom: 2px solid transparent;
  cursor: pointer;
  font-size: 14px;
}
.tab-btn.active { color: #1c6b45; border-bottom-color: #1c6b45; font-weight: 600; }

.workspace-main { flex: 1; padding: 24px 28px 48px; }
.panel { max-width: 1080px; margin: 0 auto; }

.panel-toolbar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
  margin-bottom: 16px;
  flex-wrap: wrap;
}
.panel-heading { margin: 0; font-size: 18px; }
.panel-sub { margin: 0; font-size: 13px; color: #6a7871; }
.filters { display: flex; gap: 10px; flex-wrap: wrap; }
.filters select, .filters input, .ticket-compose textarea, .dialog textarea,
.form-grid input, .form-grid select {
  border: 1px solid #cfd8cf;
  border-radius: 8px;
  padding: 8px 12px;
  font-size: 14px;
  background: #fff;
  color: inherit;
}
.stat-row { display: flex; align-items: center; gap: 10px; flex-wrap: wrap; }
.stat { font-size: 13px; padding: 4px 10px; border-radius: 999px; background: #eef2ee; }
.stat.pending { background: #fff3d6; color: #8a6100; }
.stat.approved { background: #dff3e6; color: #1c6b45; }
.stat.rejected { background: #fbe3e1; color: #a3352b; }

.split { display: grid; grid-template-columns: minmax(260px, 340px) 1fr; gap: 20px; align-items: start; }
.record-list { list-style: none; margin: 0; padding: 0; display: flex; flex-direction: column; gap: 8px; }
.record-item {
  background: #fff;
  border: 1px solid #e3e8e2;
  border-radius: 12px;
  padding: 12px 14px;
  cursor: pointer;
  transition: border-color 0.15s, box-shadow 0.15s;
}
.record-item.active { border-color: #1c6b45; box-shadow: 0 4px 16px rgba(28, 107, 69, 0.12); }
.record-head { display: flex; align-items: center; justify-content: space-between; gap: 8px; }
.record-meta { margin-top: 6px; font-size: 13px; color: #6a7871; display: flex; gap: 8px; align-items: center; flex-wrap: wrap; }

.detail-card { background: #fff; border: 1px solid #e3e8e2; border-radius: 14px; padding: 20px; }
.detail-head { display: flex; align-items: flex-start; justify-content: space-between; gap: 12px; }
.detail-head h3 { margin: 0; font-size: 17px; }
.detail-head p { margin: 4px 0 0; font-size: 13px; color: #6a7871; }
.detail-grid { display: grid; grid-template-columns: 1fr 1fr; gap: 12px 20px; margin: 18px 0; }
.detail-grid .full { grid-column: 1 / -1; }
.detail-grid dt { font-size: 12px; color: #8a978d; margin-bottom: 2px; }
.detail-grid dd { margin: 0; font-size: 14px; }
.detail-actions { display: flex; align-items: center; gap: 12px; margin-top: 8px; flex-wrap: wrap; }

.badge { font-size: 12px; padding: 3px 9px; border-radius: 999px; background: #eef2ee; color: #4a564d; }
.badge.warning { background: #fff3d6; color: #8a6100; }
.badge.success { background: #dff3e6; color: #1c6b45; }
.badge.danger { background: #fbe3e1; color: #a3352b; }
.badge.info { background: #dceafc; color: #1c4f8a; }
.badge.priority { background: #ece4fb; color: #5b3ca8; }
.tag { font-size: 12px; padding: 2px 8px; border-radius: 6px; background: #eef2ee; color: #4a564d; }
.tag.warning { background: #fff3d6; color: #8a6100; }

.primary-btn, .danger-btn, .ghost-btn, .secondary-btn {
  border: none;
  border-radius: 9px;
  padding: 9px 18px;
  font-size: 14px;
  cursor: pointer;
}
.primary-btn { background: #1c6b45; color: #fff; }
.danger-btn { background: #a3352b; color: #fff; }
.ghost-btn { background: #eef2ee; color: #3a463d; display: inline-flex; align-items: center; gap: 6px; }
.secondary-btn {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  border: 1px solid #1c6b45;
  background: #fff;
  color: #1c6b45;
  align-self: flex-start;
}
.primary-btn:disabled, .danger-btn:disabled, .ghost-btn:disabled, .secondary-btn:disabled { opacity: 0.55; cursor: not-allowed; }
.spin { animation: spin 0.8s linear infinite; }
@keyframes spin { to { transform: rotate(360deg); } }

.inline-message { font-size: 13px; padding: 8px 12px; border-radius: 8px; margin: 0 0 14px; }
.inline-message.success { background: #dff3e6; color: #1c6b45; }
.inline-message.error { background: #fbe3e1; color: #a3352b; }
.empty { font-size: 14px; color: #8a978d; padding: 20px; text-align: center; }
.hint { font-size: 13px; color: #8a6100; }

.ticket-compose { display: flex; flex-direction: column; gap: 10px; margin-bottom: 16px; }
.ticket-compose textarea { resize: vertical; }
.ticket-compose .primary-btn { align-self: flex-start; }
.ticket-card { background: #fff; border: 1px solid #e3e8e2; border-radius: 14px; padding: 22px; }
.ticket-head { display: flex; align-items: flex-start; justify-content: space-between; gap: 12px; }
.ticket-head h3 { margin: 0; font-size: 17px; }
.ticket-head p { margin: 4px 0 0; font-size: 13px; color: #6a7871; }
.ticket-badges { display: flex; gap: 8px; }
.ticket-missing { margin: 6px 0 12px; display: flex; align-items: center; gap: 8px; flex-wrap: wrap; }
.action-items { margin: 0 0 16px; padding-left: 18px; color: #4a564d; font-size: 14px; display: flex; flex-direction: column; gap: 4px; }

.dialog-mask {
  position: fixed;
  inset: 0;
  background: rgba(17, 27, 22, 0.45);
  display: grid;
  place-items: center;
  z-index: 20;
}
.dialog {
  background: #fff;
  border-radius: 16px;
  padding: 26px;
  width: min(460px, 90vw);
  box-shadow: 0 20px 60px rgba(0, 0, 0, 0.2);
}
.dialog h3 { margin: 0 0 4px; }
.dialog-sub { margin: 0 0 16px; font-size: 13px; color: #6a7871; }
.dialog textarea { width: 100%; resize: vertical; }
.dialog-actions { display: flex; justify-content: flex-end; gap: 10px; margin-top: 18px; }
.form-grid { display: grid; grid-template-columns: 1fr 1fr; gap: 12px; }
.form-grid label { display: flex; flex-direction: column; gap: 6px; font-size: 13px; color: #4a564d; }
.form-grid .full { grid-column: 1 / -1; }

/* ---------- 区块标题（员工目录 / 个人中心 / 服务工单 / 管理入口共用） ---------- */
.directory-heading,
.personal-heading,
.ticket-heading,
.section-heading {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 16px;
  margin-bottom: 18px;
  flex-wrap: wrap;
}
.directory-heading h2,
.personal-heading h2,
.ticket-heading h2,
.section-heading h2 { margin: 2px 0 0; font-size: 18px; }
.directory-heading p,
.personal-heading p,
.section-heading p { margin: 6px 0 0; font-size: 13px; color: #6a7871; }
.personal-heading span,
.ticket-heading span,
.section-heading span {
  font-size: 11px;
  font-weight: 800;
  letter-spacing: 0.08em;
  color: #6f8c7b;
}

/* ---------- 员工目录：左侧筛选面板固定宽度，右侧详情稳定占位 ---------- */
.directory-layout {
  display: grid;
  grid-template-columns: 300px minmax(0, 1fr);
  gap: 20px;
  align-items: start;
}
.directory-layout > .directory-picker {
  position: sticky;
  top: 20px;
}
.employee-detail-pane {
  background: #fff;
  border: 1px solid #e3e8e2;
  border-radius: 14px;
  padding: 22px;
  min-height: 340px;
}
.detail-loading,
.detail-empty {
  display: grid;
  place-items: center;
  min-height: 280px;
  color: #8a978d;
  font-size: 14px;
}

/* ---------- 服务工单 ---------- */
.ticket-steps {
  display: flex;
  align-items: center;
  gap: 18px;
  margin: 0;
  padding: 0;
  list-style: none;
}
.ticket-steps li {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  font-size: 13px;
  color: #8a978d;
}
.ticket-steps li span {
  display: grid;
  place-items: center;
  width: 24px;
  height: 24px;
  border-radius: 50%;
  background: #eef2ee;
  color: #6a7871;
  font-size: 12px;
  font-weight: 700;
}
.ticket-steps li.active { color: #1c6b45; font-weight: 600; }
.ticket-steps li.active span { background: #1c6b45; color: #fff; }
.ticket-steps li + li::before {
  content: "";
  width: 22px;
  height: 1px;
  background: #d5ddd5;
  margin-right: 10px;
}

.ticket-compose label { font-size: 13px; color: #4a564d; font-weight: 600; }
.compose-footer {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
}
.compose-footer > span { font-size: 12px; color: #8a978d; }

.ticket-review-grid {
  display: grid;
  grid-template-columns: minmax(0, 1.6fr) minmax(0, 1fr);
  gap: 16px 28px;
  margin: 18px 0;
  padding: 16px 18px;
  border-radius: 10px;
  background: #f7f9f6;
}
.ticket-details, .routing-details { margin: 0; display: flex; flex-direction: column; gap: 12px; }
.ticket-details dt, .routing-details dt { font-size: 12px; color: #8a978d; margin-bottom: 2px; }
.ticket-details dd, .routing-details dd { margin: 0; font-size: 14px; line-height: 1.6; }

.missing-information {
  border: 1px solid #eadfc0;
  border-radius: 12px;
  background: #fffaf0;
  padding: 16px;
  margin: 0 0 16px;
  display: flex;
  flex-direction: column;
  gap: 12px;
}
.missing-information header {
  display: flex;
  align-items: flex-start;
  gap: 10px;
  color: #8a6100;
}
.missing-information header strong { font-size: 14px; }
.missing-information header p { margin: 4px 0 0; font-size: 13px; color: #a3852f; }
.missing-information textarea {
  border: 1px solid #e2d6b4;
  border-radius: 8px;
  padding: 8px 12px;
  font-size: 14px;
  background: #fff;
  resize: vertical;
}

.handling-plan { margin-bottom: 16px; }
.handling-plan strong { display: block; font-size: 13px; color: #4a564d; margin-bottom: 8px; }
.handling-plan ol {
  margin: 0;
  padding-left: 20px;
  font-size: 13px;
  color: #5c6a60;
  display: flex;
  flex-direction: column;
  gap: 4px;
}

.ticket-actions { display: flex; align-items: center; gap: 12px; flex-wrap: wrap; }
.ready-hint { font-size: 13px; color: #1c6b45; }

/* ---------- 管理员入口 ---------- */
.admin-capabilities {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 14px;
  margin-bottom: 18px;
}
.admin-capabilities article {
  display: flex;
  align-items: flex-start;
  gap: 12px;
  background: #fff;
  border: 1px solid #e3e8e2;
  border-radius: 12px;
  padding: 16px;
  color: #1c6b45;
}
.admin-capabilities strong { display: block; font-size: 14px; color: #17211b; }
.admin-capabilities article span { font-size: 12px; color: #6a7871; }
.access-boundary {
  display: flex;
  align-items: flex-start;
  gap: 10px;
  border: 1px solid #d8e4da;
  border-radius: 12px;
  background: #f2f7f3;
  padding: 14px 16px;
  color: #1c6b45;
}
.access-boundary p { margin: 0; font-size: 13px; color: #4a564d; }
.access-boundary strong { display: block; margin-bottom: 2px; }
.primary-link.compact {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  margin-top: 0;
  padding: 8px 14px;
  font-size: 13px;
}

@media (max-width: 760px) {
  .split, .directory-layout, .ticket-review-grid { grid-template-columns: 1fr; }
  .directory-layout > .directory-picker { position: static; }
  .admin-capabilities { grid-template-columns: 1fr; }
  .detail-grid, .form-grid { grid-template-columns: 1fr; }
}
</style>

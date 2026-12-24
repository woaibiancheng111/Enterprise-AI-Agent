<template>
  <div class="people">
    <header class="page-heading">
      <div>
        <h1>{{ canManage ? '员工服务' : '个人服务' }}</h1>
        <p>{{ canManage ? '查询员工档案与申请记录，代办请假和报销。' : '查看假期余额，提交请假和报销申请，跟进审批进度。' }}</p>
      </div>
    </header>
    <div class="employee-layout" :class="{ 'with-directory': canManage }">
      <aside v-if="canManage" class="panel directory">
        <h2>员工目录</h2>
        <form class="directory-filters" @submit.prevent="refreshDirectory">
          <input v-model.trim="search" type="search" aria-label="搜索员工" placeholder="工号、姓名、邮箱或岗位" />
          <select v-model="department" aria-label="筛选部门" :disabled="loading" @change="refreshDirectory">
            <option value="all">全部部门</option>
            <option v-for="item in departments" :key="item" :value="item">{{ item }}</option>
          </select>
          <button type="submit" class="secondary-btn" :disabled="loading">查询</button>
        </form>
        <div class="directory-list">
          <button
            v-for="member in employees"
            :key="member.employeeId"
            type="button"
            class="directory-item"
            :aria-pressed="selectedId === member.employeeId"
            :disabled="loading"
            @click="selectEmployee(member.employeeId)"
          >
            <strong>{{ member.name }}</strong>
            <span>{{ member.employeeId }}</span>
            <small>{{ member.department }} · {{ member.position }}</small>
          </button>
          <p v-if="!employees.length && !loading && !error" class="empty">未找到符合条件的员工</p>
        </div>
      </aside>

      <section class="overview" :aria-busy="loading">
        <p v-if="confirmation" role="status" class="success">{{ confirmation }}</p>
        <p v-if="error" role="alert" class="error">{{ error }}</p>

        <section class="panel profile">
          <header>
            <div v-if="employee" class="identity">
              <span class="avatar" aria-hidden="true">{{ employee.name.slice(0, 1) }}</span>
              <div>
                <h2>{{ employee.name }}</h2>
                <p>{{ employee.employeeId }} · {{ employee.department }} · {{ employee.position }}</p>
              </div>
            </div>
            <p v-else-if="loading">正在加载员工档案…</p>
            <p v-else-if="!error">{{ emptyProfileText }}</p>
            <button class="secondary-btn" type="button" :disabled="loading" @click="refreshDirectory">
              {{ loading ? '刷新中…' : '刷新' }}
            </button>
          </header>
          <template v-if="employee">
            <div class="contact">
              <span>{{ employee.email }}</span>
              <span>{{ employee.phone }}</span>
              <span>入职 {{ employee.joinDate }}</span>
            </div>
            <div class="actions">
              <button type="button" class="primary-btn" :disabled="loading" @click="openForm('leave')">
                {{ onBehalf ? '代办请假' : '申请请假' }}
              </button>
              <button type="button" class="secondary-btn" :disabled="loading" @click="openForm('reimbursement')">
                {{ onBehalf ? '代办报销' : '申请报销' }}
              </button>
              <button type="button" class="secondary-btn" @click="router.push({ name: 'policy' })">查制度</button>
            </div>
          </template>
        </section>

        <template v-if="overview && employee">
          <section class="panel balances">
            <h2>假期余额</h2>
            <dl v-if="overview.leaveBalance">
              <div v-for="(days, label) in balances" :key="label">
                <dt>{{ label }}</dt>
                <dd><strong>{{ days }}</strong> 天</dd>
              </div>
            </dl>
            <p v-else class="empty">尚未配置假期余额</p>
          </section>

          <section class="panel applications">
            <header>
              <h2>申请记录</h2>
              <span>共 {{ overview.summary.total }} 条 · {{ overview.summary.pending }} 条待审批</span>
            </header>
            <ApplicationRecord
              v-for="application in overview.applications"
              :key="`${application.type}-${application.applicationId}`"
              :application="application"
            />
            <p v-if="!overview.applications.length" class="empty">暂无申请记录</p>
          </section>
        </template>
      </section>
    </div>

    <ApplicationForm
      v-if="formType && employee"
      :key="formType"
      :employee="employee"
      :type="formType"
      @close="formType = null"
      @submitted="onSubmitted"
    />
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, ref, watch } from "vue";
import { useRoute, useRouter } from "vue-router";
import ApplicationForm from "../components/ApplicationForm.vue";
import ApplicationRecord from "../components/ApplicationRecord.vue";
import { extractErrorMessage, getEmployeeOverview, getMyEmployeeOverview, listEmployees } from "../services/enterpriseApi";
import type { EmployeeCard, EmployeeOverviewResponse, UserProfile, WorkflowApplicationType } from "../types/enterprise";

const props = defineProps<{ user: UserProfile }>();
const route = useRoute();
const router = useRouter();
const canManage = computed(() => props.user.permissions.includes("EMPLOYEE_DIRECTORY_READ"));
const employees = ref<EmployeeCard[]>([]);
const departments = ref<string[]>([]);
const search = ref("");
const department = ref("all");
const selectedId = ref("");
const overview = ref<EmployeeOverviewResponse | null>(null);
const employee = computed(() => overview.value?.employee);
const onBehalf = computed(() => canManage.value && employee.value?.employeeId !== props.user.employeeId);
const loading = ref(false);
const error = ref("");
const confirmation = ref("");
const formType = ref<WorkflowApplicationType | null>(null);
const pendingAction = computed(() => {
  const action = route.query.action;
  return action === "leave" || action === "reimbursement" ? action : null;
});
const emptyProfileText = computed(() => {
  if (!canManage.value) return "当前账号尚未关联员工档案";
  if (pendingAction.value === "leave") return "请在员工目录中选择要代办请假的员工。";
  if (pendingAction.value === "reimbursement") return "请在员工目录中选择要代办报销的员工。";
  return "请在员工目录中选择员工，查看档案和申请记录。";
});
const balances = computed(() => {
  const balance = overview.value?.leaveBalance;
  if (!balance) return {};
  return { 年假: balance.annualLeave, 病假: balance.sickLeave, 婚假: balance.marriageLeave, 产假: balance.maternityLeave };
});

onMounted(refreshDirectory);

watch(pendingAction, action => {
  if (action && canManage.value) {
    selectedId.value = "";
    overview.value = null;
  }
});

watch([pendingAction, employee, loading], ([action, member, busy]) => {
  if (busy || !member || !action) return;
  openForm(action);
  const query = { ...route.query };
  delete query.action;
  void router.replace({ path: route.path, query, hash: route.hash });
});

function openForm(type: WorkflowApplicationType) {
  confirmation.value = "";
  formType.value = type;
}

function refreshDirectory() {
  return loadEmployee(true);
}

function selectEmployee(employeeId: string) {
  selectedId.value = employeeId;
  return loadEmployee(false);
}

async function loadEmployee(refreshList: boolean) {
  if (loading.value) return;
  loading.value = true;
  error.value = "";
  confirmation.value = "";
  overview.value = null;
  try {
    if (!canManage.value) {
      overview.value = await getMyEmployeeOverview();
      return;
    }
    if (refreshList) {
      const keyword = search.value;
      const result = await listEmployees(keyword, department.value);
      employees.value = result.employees;
      if (!keyword && department.value === "all") {
        departments.value = [...new Set(employees.value.map(item => item.department).filter(Boolean))].sort();
      }
      if (!employees.value.some(item => item.employeeId === selectedId.value)) {
        selectedId.value = "";
      }
    }
    if (selectedId.value) {
      const result = await getEmployeeOverview(selectedId.value);
      if (result.employee?.employeeId === selectedId.value) overview.value = result;
    }
  } catch (err) {
    error.value = `加载员工信息失败，${extractErrorMessage(err)}`;
  } finally {
    loading.value = false;
  }
}

async function onSubmitted(message: string) {
  formType.value = null;
  await loadEmployee(false);
  confirmation.value = message;
}
</script>

<style scoped>
.people, .applications { container-type: inline-size; }
.employee-layout, .overview { display: grid; gap: 18px; align-items: start; min-width: 0; }
.employee-layout { grid-template-columns: minmax(0, 1fr); color: var(--ink); }
.employee-layout.with-directory { grid-template-columns: minmax(230px, 25%) minmax(0, 1fr); }
.overview { grid-template-columns: minmax(0, 1fr); }
.panel {
  min-width: 0;
  padding: 22px;
  background: var(--surface);
  border: 1px solid var(--line);
  border-radius: var(--radius-lg);
  box-shadow: var(--shadow-sm);
  transition: box-shadow var(--duration-normal) var(--ease-out);
}

.panel:hover { box-shadow: var(--shadow-md); }
.panel h2 { margin: 0; font-size: 17px; font-weight: 650; }
.panel p, .overview > p { margin: 0; line-height: 1.6; font-size: 14px; overflow-wrap: anywhere; }
.panel p, .contact, .balances dt, .applications header span { color: var(--muted); }
.panel .empty { margin: 16px 0; text-align: center; }
.directory { padding: 18px; }
.directory-filters { display: grid; grid-template-columns: minmax(0, 1fr) auto; gap: 9px; margin: 16px 0; }
.directory-filters input { grid-column: 1 / -1; }
.directory-list { display: grid; gap: 5px; max-height: 58vh; overflow: auto; }
.directory-item {
  display: grid;
  grid-template-columns: minmax(0, 1fr) auto;
  text-align: left;
  gap: 5px;
  padding: 12px;
  border: 1px solid transparent;
  border-radius: 9px;
  color: var(--ink);
  background: var(--surface);
  font-size: 14px;
  cursor: pointer;
  overflow-wrap: anywhere;
}

.directory-item span, .directory-item small { font-size: 13px; color: var(--muted); }
.directory-item small { grid-column: 1 / -1; }
.directory-item:hover { background: var(--primary-soft); }
.directory-item[aria-pressed="true"] { background: var(--accent-soft); border-color: var(--accent); color: var(--primary); }
.profile header, .identity, .contact, .actions, .applications header { display: flex; align-items: center; gap: 12px; }
.profile header, .applications header { justify-content: space-between; flex-wrap: wrap; }
.identity { overflow-wrap: anywhere; }
.identity h2 { font-size: 20px; margin-bottom: 3px; }
.directory-filters input, .directory-filters select {
  min-width: 0;
  padding: 9px 11px;
  border: 1px solid var(--line-strong);
  border-radius: 8px;
  color: var(--ink);
  background: var(--surface);
}
.directory-filters input:focus, .directory-filters select:focus { border-color: var(--primary); outline: 2px solid rgb(42 92 72 / 14%); }
.avatar {
  display: grid;
  place-items: center;
  width: 48px;
  height: 48px;
  flex: none;
  font-size: 21px;
  color: var(--primary);
  background: var(--accent-soft);
  border-radius: 50%;
}

.contact { margin-top: 16px; flex-wrap: wrap; gap: 6px 24px; font-size: 14px; overflow-wrap: anywhere; }
.actions { margin-top: 20px; flex-wrap: wrap; gap: 10px; }
.balances dl { display: grid; grid-template-columns: repeat(4, 1fr); gap: 18px 10px; margin: 18px 0 0; }
.balances dt, .balances dd, .applications header span { font-size: 14px; }
.balances dd { margin: 6px 0 0; }
.balances strong { font-size: 25px; font-variant-numeric: tabular-nums; margin-right: 4px; }
.applications { padding-bottom: 4px; }
.applications header { margin-bottom: 16px; }

@container (max-width: 770px) {
  .employee-layout.with-directory { grid-template-columns: minmax(0, 1fr); }
  .directory-list { max-height: 150px; }
}

@container (max-width: 500px) {
  .panel { padding: 16px; }
  .applications { padding-bottom: 0; }
  .balances dl { grid-template-columns: repeat(2, 1fr); }
  .actions { gap: 8px; }
  .actions button { flex: auto; }
}
</style>

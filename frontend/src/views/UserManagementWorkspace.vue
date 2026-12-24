<template>
  <section>
    <header class="page-heading">
      <div>
        <h1>账号管理</h1>
        <p>共 {{ accounts.length }} 个账号，{{ accounts.filter(account => account.enabled).length }} 个已启用。角色与启用状态修改后立即生效。</p>
      </div>
      <button type="button" class="secondary-btn" :disabled="busy" @click="refresh">
        <RefreshCw :size="15" aria-hidden="true" />刷新
      </button>
    </header>
    <HrSync @applied="refresh" />
    <section class="surface employee-import">
      <div>
        <h2>导入员工</h2>
        <p>使用 UTF-8 CSV 新建员工档案、登录账号和假期余额。每批最多 200 人，遇到重复工号或填写错误时整批取消。</p>
        <details>
          <summary>填写说明</summary>
          <p>必填工号、姓名、部门、入职日期（YYYY-MM-DD）和初始密码（至少 8 个字符，最多 72 字节）。员工使用工号登录，字母会转为大写。</p>
          <p>角色填“员工”或“HR”，默认员工。四项余额以天为单位，填写非负整数，全部留空表示尚未配置。</p>
        </details>
      </div>
      <div class="import-actions">
        <button class="secondary-btn" type="button" :disabled="busy" @click="downloadTemplate"><Download :size="15" />下载模板</button>
        <input ref="picker" hidden type="file" accept=".csv,text/csv" @change="selectFile" />
        <button class="primary-btn" type="button" :disabled="busy" @click="picker?.click()"><Upload :size="15" />选择 CSV</button>
      </div>
      <div v-if="selectedFile" class="import-confirm">
        <span>{{ selectedFile.name }}</span>
        <button class="secondary-btn" type="button" :disabled="busy" @click="selectedFile = null">取消</button>
        <button class="primary-btn" type="button" :disabled="busy" @click="submitImport">{{ busy ? '导入中…' : '确认导入' }}</button>
      </div>
    </section>
    <p v-if="error" class="error" role="alert">{{ error }}</p>
    <p v-if="message" class="success" role="status">{{ message }}</p>
    <section class="surface" :aria-busy="busy">
      <div v-for="account in accounts" :key="account.userId" class="account">
        <div class="identity">
          <strong>{{ account.displayName }}</strong>
          <small v-if="account.userId === user.userId">当前账号</small>
          <p>{{ account.username }} · {{ account.employeeId || '未绑定员工' }}</p>
        </div>
        <label>
          <span>角色</span>
          <select :value="account.role" :disabled="busy || account.userId === user.userId" @change="updateRole(account, $event)">
            <option value="EMPLOYEE" :disabled="!account.employeeId">员工</option>
            <option value="HR" :disabled="!account.employeeId">HR</option>
            <option value="MANAGER" :disabled="!account.employeeId">部门主管</option>
            <option value="DIRECTOR" :disabled="!account.employeeId">部门总监</option>
            <option value="FINANCE" :disabled="!account.employeeId">财务复核</option>
            <option value="HR_LEAD" :disabled="!account.employeeId">HR 负责人</option>
            <option value="ADMIN">管理员</option>
          </select>
        </label>
        <label class="toggle">
          <input type="checkbox" :checked="account.enabled" :disabled="busy || account.userId === user.userId" @change="updateEnabled(account, $event)" />
          启用账号
        </label>
      </div>
      <p v-if="!accounts.length && !error" class="empty">{{ busy ? '正在读取账号…' : '暂无系统账号' }}</p>
    </section>
  </section>
</template>

<script setup lang="ts">
import HrSync from "../components/HrSync.vue";
import { onMounted, ref } from "vue";
import { Download, RefreshCw, Upload } from "@lucide/vue";
import { employeeImportTemplate, extractErrorMessage, importEmployees, listUserAccounts, updateUserAccess } from "../services/enterpriseApi";
import type { UserAccount, UserProfile, UserRole } from "../types/enterprise";

const props = defineProps<{ user: UserProfile }>();
const accounts = ref<UserAccount[]>([]);
const busy = ref(false);
const error = ref("");
const message = ref("");
const picker = ref<HTMLInputElement | null>(null);
const selectedFile = ref<File | null>(null);

onMounted(refresh);

async function downloadTemplate() {
  error.value = "";
  try {
    const url = URL.createObjectURL(await employeeImportTemplate());
    const link = document.createElement("a");
    link.href = url;
    link.download = "员工导入模板.csv";
    link.click();
    URL.revokeObjectURL(url);
  } catch (cause) {
    error.value = extractErrorMessage(cause);
  }
}

function selectFile(event: Event) {
  const input = event.target as HTMLInputElement;
  selectedFile.value = input.files?.[0] ?? null;
  input.value = "";
  error.value = "";
  message.value = "";
}

async function submitImport() {
  if (busy.value || !selectedFile.value) return;
  busy.value = true;
  error.value = "";
  message.value = "";
  try {
    const count = await importEmployees(selectedFile.value);
    selectedFile.value = null;
    message.value = `已导入 ${count} 名员工，可使用工号和初始密码登录。`;
    accounts.value = await listUserAccounts();
  } catch (cause) {
    error.value = extractErrorMessage(cause);
  } finally {
    busy.value = false;
  }
}

async function refresh() {
  if (busy.value) return;
  busy.value = true;
  error.value = "";
  message.value = "";
  try {
    accounts.value = await listUserAccounts();
  } catch (cause) {
    error.value = extractErrorMessage(cause);
  } finally {
    busy.value = false;
  }
}

async function updateRole(account: UserAccount, event: Event) {
  const input = event.target as HTMLSelectElement;
  await save(account, { role: input.value as UserRole });
  input.value = account.role;
}

async function updateEnabled(account: UserAccount, event: Event) {
  const input = event.target as HTMLInputElement;
  await save(account, { enabled: input.checked });
  input.checked = account.enabled;
}

async function save(account: UserAccount, access: { role?: UserRole; enabled?: boolean }) {
  if (busy.value || account.userId === props.user.userId) return;
  busy.value = true;
  error.value = "";
  message.value = "";
  try {
    const updated = await updateUserAccess(account.userId, access);
    Object.assign(account, updated);
    message.value = `已更新 ${account.displayName} 的账号权限。`;
  } catch (cause) {
    error.value = extractErrorMessage(cause);
  } finally {
    busy.value = false;
  }
}
</script>

<style scoped>
.employee-import { display: grid; grid-template-columns: minmax(0, 1fr) auto; align-items: center; gap: 16px; padding: 20px; margin-bottom: 18px; }
.employee-import p { margin: 7px 0 0; font-size: 12px; color: var(--muted); line-height: 1.75; }
.employee-import summary { margin-top: 9px; color: var(--primary); font-size: 12px; cursor: pointer; }
.import-actions, .import-confirm { display: flex; flex-wrap: wrap; gap: 8px; align-items: center; }
.import-confirm { grid-column: 1 / -1; padding-top: 15px; border-top: 1px solid var(--line); }
.import-confirm span { font-size: 13px; margin-right: auto; overflow-wrap: anywhere; }
.account { display: grid; grid-template-columns: minmax(0, 1fr) 180px 120px; align-items: center; gap: 14px; padding: 18px 20px; }
.account + .account { border-top: 1px solid var(--line); }
.identity { font-size: 14px; overflow-wrap: anywhere; }
.identity small { margin-left: 8px; color: var(--primary); }
.identity p, .empty { margin: 6px 0 0; color: var(--muted); font-size: 12px; }
.empty { padding: 20px; text-align: center; }
label { display: flex; align-items: center; gap: 9px; color: var(--ink-secondary); font-size: 13px; }
select { padding: 8px 10px; border: 1px solid var(--line-strong); border-radius: 8px; }
input { width: 16px; height: 16px; margin: 0; accent-color: var(--primary); }
@media (max-width: 670px) {
  .employee-import { grid-template-columns: minmax(0, 1fr); padding: 14px; }
  .account { grid-template-columns: 1fr auto; padding: 14px; }
  .identity { grid-column: 1 / -1; }
  .toggle { justify-self: end; }
}
</style>

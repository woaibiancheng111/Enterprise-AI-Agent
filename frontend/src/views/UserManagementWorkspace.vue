<template>
  <section>
    <header class="page-heading">
      <div>
        <h1>账号管理</h1>
        <p>调整角色或启停账号，修改会立即生效。</p>
      </div>
      <button type="button" class="secondary-btn" :disabled="busy" @click="refresh">
        <RefreshCw :size="15" aria-hidden="true" />刷新
      </button>
    </header>
    <HrSync @applied="refresh" />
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
import { RefreshCw } from "@lucide/vue";
import { extractErrorMessage, listUserAccounts, updateUserAccess } from "../services/enterpriseApi";
import type { UserAccount, UserProfile, UserRole } from "../types/enterprise";

const props = defineProps<{ user: UserProfile }>();
const accounts = ref<UserAccount[]>([]);
const busy = ref(false);
const error = ref("");
const message = ref("");

onMounted(refresh);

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
.account { display: grid; grid-template-columns: minmax(0, 1fr) 180px 120px; align-items: center; gap: 14px; padding: 18px 20px; }
.account + .account { border-top: 1px solid var(--line); }
.identity { font-size: 14px; overflow-wrap: anywhere; }
.identity small { margin-left: 8px; color: var(--blue); }
.identity p, .empty { margin: 6px 0 0; color: var(--muted); font-size: 12px; }
.empty { padding: 20px; text-align: center; }
label { display: flex; align-items: center; gap: 9px; color: #53647c; font-size: 13px; }
select { padding: 8px 10px; border: 1px solid #d7e0eb; border-radius: 8px; }
input { width: 16px; height: 16px; margin: 0; accent-color: var(--blue); }
@media (max-width: 670px) {
  .account { grid-template-columns: 1fr auto; padding: 14px; }
  .identity { grid-column: 1 / -1; }
  .toggle { justify-self: end; }
}
</style>

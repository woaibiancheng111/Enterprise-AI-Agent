<template>
  <div :class="['overview', { wide }]">
    <header class="overview-head">
      <div>
        <h3>{{ employee?.name }}</h3>
        <p>{{ employee?.employeeId }} · {{ employee?.department }} · {{ employee?.position }}</p>
      </div>
    </header>

    <dl class="profile-grid">
      <div><dt>邮箱</dt><dd>{{ employee?.email || "—" }}</dd></div>
      <div><dt>电话</dt><dd>{{ employee?.phone || "—" }}</dd></div>
      <div><dt>入职日期</dt><dd>{{ employee?.joinDate || "—" }}</dd></div>
    </dl>

    <div v-if="balance" class="balance-row">
      <div class="balance-chip"><span>年假</span><strong>{{ balance.annualLeave }}</strong></div>
      <div class="balance-chip"><span>病假</span><strong>{{ balance.sickLeave }}</strong></div>
      <div class="balance-chip"><span>婚假</span><strong>{{ balance.marriageLeave }}</strong></div>
      <div class="balance-chip"><span>产假</span><strong>{{ balance.maternityLeave }}</strong></div>
    </div>

    <div class="summary-row">
      <span class="summary pending">待审批 {{ overview.summary.pending }}</span>
      <span class="summary approved">已通过 {{ overview.summary.approved }}</span>
      <span class="summary rejected">已驳回 {{ overview.summary.rejected }}</span>
    </div>

    <ul v-if="overview.applications.length" class="app-list">
      <li v-for="app in overview.applications" :key="`${app.type}-${app.applicationId}`">
        <span class="tag">{{ app.type === "leave" ? "请假" : "报销" }}</span>
        <span class="app-summary">{{ appSummary(app) }}</span>
        <span :class="['badge', statusTone(app.status)]">{{ statusLabel(app.status) }}</span>
      </li>
    </ul>
    <p v-else class="empty">暂无业务申请记录。</p>
  </div>
</template>

<script setup lang="ts">
import { computed } from "vue";
import type { EmployeeOverviewResponse, WorkflowApplication } from "../types/enterprise";

const props = defineProps<{ overview: EmployeeOverviewResponse; wide?: boolean }>();

const employee = computed(() => props.overview.employee);
const balance = computed(() => props.overview.leaveBalance);

function appSummary(app: WorkflowApplication): string {
  if (app.type === "leave") return `${app.startDate} 至 ${app.endDate} · ${app.days ?? 0} 天`;
  return `${Number(app.amount ?? 0).toFixed(2)} 元`;
}

function statusLabel(status: string): string {
  return { PENDING: "待审批", APPROVED: "已通过", REJECTED: "已驳回" }[status] ?? status;
}

function statusTone(status: string): string {
  return { PENDING: "warning", APPROVED: "success", REJECTED: "danger" }[status] ?? "";
}
</script>

<style scoped>
.overview { display: flex; flex-direction: column; gap: 16px; }
.overview.wide {
  background: #fff;
  border: 1px solid #e3e8e2;
  border-radius: 14px;
  padding: 22px;
}
.overview-head h3 { margin: 0; font-size: 17px; }
.overview-head p { margin: 4px 0 0; font-size: 13px; color: #6a7871; }

.profile-grid { display: grid; grid-template-columns: repeat(3, 1fr); gap: 12px; margin: 0; }
.profile-grid dt { font-size: 12px; color: #8a978d; margin-bottom: 2px; }
.profile-grid dd { margin: 0; font-size: 14px; }

.balance-row { display: flex; gap: 10px; flex-wrap: wrap; }
.balance-chip {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 2px;
  background: #eef5ef;
  border-radius: 10px;
  padding: 8px 16px;
}
.balance-chip span { font-size: 12px; color: #6a7871; }
.balance-chip strong { font-size: 18px; color: #1c6b45; }

.summary-row { display: flex; gap: 8px; flex-wrap: wrap; }
.summary { font-size: 13px; padding: 4px 10px; border-radius: 999px; }
.summary.pending { background: #fff3d6; color: #8a6100; }
.summary.approved { background: #dff3e6; color: #1c6b45; }
.summary.rejected { background: #fbe3e1; color: #a3352b; }

.app-list { list-style: none; margin: 0; padding: 0; display: flex; flex-direction: column; gap: 8px; }
.app-list li {
  display: flex;
  align-items: center;
  gap: 10px;
  background: #f7f9f6;
  border-radius: 10px;
  padding: 8px 12px;
  font-size: 13px;
}
.app-summary { flex: 1; color: #4a564d; }
.tag { font-size: 12px; padding: 2px 8px; border-radius: 6px; background: #eef2ee; color: #4a564d; }
.badge { font-size: 12px; padding: 3px 9px; border-radius: 999px; background: #eef2ee; }
.badge.warning { background: #fff3d6; color: #8a6100; }
.badge.success { background: #dff3e6; color: #1c6b45; }
.badge.danger { background: #fbe3e1; color: #a3352b; }
.empty { font-size: 13px; color: #8a978d; }

@media (max-width: 760px) {
  .profile-grid { grid-template-columns: 1fr; }
}
</style>

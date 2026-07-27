<template>
  <section class="directory-picker" aria-label="员工选择">
    <header>
      <div>
        <h2>员工列表</h2>
        <p>{{ employees.length }} 位匹配员工</p>
      </div>
      <button
        type="button"
        class="icon-button"
        :disabled="loading"
        title="刷新员工列表"
        aria-label="刷新员工列表"
        @click="emit('refresh')"
      >
        <RefreshCw :size="16" :class="{ spin: loading }" />
      </button>
    </header>

    <label class="field">
      <span>搜索</span>
      <div class="search-input">
        <Search :size="15" />
        <input
          :value="search"
          placeholder="姓名或员工编号"
          @input="emit('update:search', ($event.target as HTMLInputElement).value)"
          @keyup.enter="emit('refresh')"
        />
      </div>
    </label>

    <label class="field">
      <span>部门</span>
      <select
        :value="department"
        @change="emit('update:department', ($event.target as HTMLSelectElement).value); emit('refresh')"
      >
        <option value="all">全部部门</option>
        <option v-for="item in departments" :key="item" :value="item">{{ item }}</option>
      </select>
    </label>

    <label class="field employee-field">
      <span>选择员工</span>
      <select
        :value="selectedEmployeeId"
        :disabled="loading || employees.length === 0"
        @change="emit('select', ($event.target as HTMLSelectElement).value)"
      >
        <option v-if="employees.length === 0" value="">没有匹配的员工</option>
        <option v-for="employee in employees" :key="employee.employeeId" :value="employee.employeeId">
          {{ employee.name }}（{{ employee.employeeId }}）
        </option>
      </select>
    </label>

    <div v-if="selectedEmployee" class="selected-summary">
      <span>{{ selectedEmployee.name.slice(0, 1) }}</span>
      <div>
        <strong>{{ selectedEmployee.name }}</strong>
        <p>{{ selectedEmployee.department }} · {{ selectedEmployee.position }}</p>
      </div>
    </div>
  </section>
</template>

<script setup lang="ts">
import { computed } from "vue";
import { RefreshCw, Search } from "@lucide/vue";
import type { EmployeeCard } from "../types/enterprise";

const props = defineProps<{
  employees: EmployeeCard[];
  departments: string[];
  selectedEmployeeId: string;
  search: string;
  department: string;
  loading: boolean;
}>();

const emit = defineEmits<{
  refresh: [];
  select: [employeeId: string];
  "update:search": [value: string];
  "update:department": [value: string];
}>();

const selectedEmployee = computed(() =>
  props.employees.find((employee) => employee.employeeId === props.selectedEmployeeId)
);
</script>

<style scoped>
.directory-picker {
  min-width: 0;
  border: 1px solid #dce3dc;
  border-radius: 8px;
  background: #ffffff;
  padding: 18px;
}

header {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 12px;
  margin-bottom: 20px;
}

h2 {
  margin: 0;
  font-size: 16px;
}

header p,
.selected-summary p {
  margin: 4px 0 0;
  color: #728078;
  font-size: 12px;
}

.icon-button {
  display: grid;
  width: 34px;
  height: 34px;
  flex: 0 0 34px;
  place-items: center;
  border: 1px solid #dce3dc;
  border-radius: 6px;
  color: #526058;
  background: #f7f9f7;
  cursor: pointer;
}

.icon-button:disabled {
  cursor: not-allowed;
  opacity: 0.5;
}

.field {
  display: flex;
  flex-direction: column;
  gap: 6px;
  margin-top: 14px;
  color: #526058;
  font-size: 12px;
}

.field select,
.search-input {
  width: 100%;
  min-height: 40px;
  border: 1px solid #cfd8cf;
  border-radius: 6px;
  color: #263229;
  background: #ffffff;
}

.field select {
  padding: 8px 10px;
}

.search-input {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 0 10px;
  color: #829087;
}

.search-input input {
  min-width: 0;
  flex: 1;
  border: 0;
  outline: 0;
  color: #263229;
  background: transparent;
}

.employee-field {
  padding-top: 14px;
  border-top: 1px solid #edf0ed;
}

.selected-summary {
  display: flex;
  align-items: center;
  gap: 10px;
  margin-top: 18px;
  padding: 12px;
  border-radius: 6px;
  background: #f2f6f2;
}

.selected-summary > span {
  display: grid;
  width: 34px;
  height: 34px;
  flex: 0 0 34px;
  place-items: center;
  border-radius: 50%;
  color: #ffffff;
  background: #276b49;
  font-size: 14px;
  font-weight: 700;
}

.selected-summary strong {
  font-size: 14px;
}

.spin {
  animation: spin 0.8s linear infinite;
}

@keyframes spin {
  to { transform: rotate(360deg); }
}
</style>

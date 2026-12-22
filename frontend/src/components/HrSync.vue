<template>
  <details class="surface sync" @toggle="onToggle">
    <summary>HR 档案同步与对账</summary>
    <p>选择 HR 导出的 JSON，先预览再应用。新增档案不创建登录账号。空主管工号会解除原直属关系。</p>
    <div class="controls">
      <input type="file" accept=".json" :disabled="busy" aria-label="选择 HR 档案批次" @change="preview" />
      <button class="secondary-btn" :disabled="busy" @click="example">下载示例</button>
      <button v-if="result?.status === 'PREVIEW'" class="primary-btn" :disabled="busy" @click="apply">应用本批变更</button>
    </div>
    <p v-if="error" role="alert" class="error">{{ error }}</p>
    <template v-if="result">
      <p role="status">{{ statuses[result.status] }} · 版本 {{ result.version }} · 新增 {{ result.inserted }} 人，更新 {{ result.updated }} 人，未变 {{ result.unchanged }} 人</p>
      <ul><li v-for="row in result.changes" :key="row.employeeId">{{ row.employeeId }} · {{ row.operation === "INSERT" ? "新建档案" : row.fields.map(key => fields[key]).join("、") }}</li></ul>
    </template>
    <h3>最近同步记录</h3>
    <p v-if="!receipts.length">暂无已应用的批次</p>
    <ul><li v-for="item in receipts" :key="item.version">
      {{ item.appliedAt.replace('T', ' ') }} · 版本 {{ item.version }} · {{ item.actor }} · 新增 {{ item.inserted }}，更新 {{ item.updated }}，未变 {{ item.unchanged }}
    </li></ul>
  </details>
</template>

<script setup lang="ts">
import { ref } from "vue";
import { http } from "../services/http";
import { extractErrorMessage } from "../services/enterpriseApi";
interface Counts { version: number; inserted: number; updated: number; unchanged: number }
interface Result extends Counts {
  status: "PREVIEW" | "APPLIED" | "REPLAY";
  changes: { employeeId: string; operation: string; fields: string[] }[];
}
interface Receipt extends Counts { appliedAt: string; actor: string }
const emit = defineEmits<{ applied: [] }>();
const statuses = { PREVIEW: "预览，尚未写入", APPLIED: "已应用", REPLAY: "该批次此前已应用，本次未重复写入" };
const fields: Record<string,string> = { name:"姓名", department:"部门", position:"岗位", email:"邮箱", phone:"电话", joinDate:"入职日期", managerId:"直属主管" };
const result = ref<Result>();
const receipts = ref<Receipt[]>([]);
const busy = ref(false);
const error = ref("");
let batch: unknown;
async function recent() {
  try { receipts.value = (await http.get<Receipt[]>("/admin/hr-sync")).data; }
  catch (e) { error.value = extractErrorMessage(e); }
}
function onToggle(event: Event) {
  if ((event.target as HTMLDetailsElement).open) recent();
}
async function preview(event: Event) {
  const input = event.target as HTMLInputElement;
  const file = input.files?.[0];
  input.value = "";
  result.value = undefined;
  if (!file) return;
  busy.value = true;
  error.value = "";
  try {
    if (file.size > 2097152) throw new Error("文件不能超过 2 MB");
    batch = JSON.parse((await file.text()).replace(/^\uFEFF/, ""));
    result.value = (await http.post<Result>("/admin/hr-sync", batch)).data;
  } catch (e) { error.value = e instanceof SyntaxError ? "请检查 JSON 格式" : extractErrorMessage(e); }
  finally { busy.value = false; }
}
async function apply() {
  if (busy.value || result.value?.status !== "PREVIEW") return;
  busy.value = true;
  error.value = "";
  try {
    result.value = (await http.post<Result>("/admin/hr-sync?preview=false", batch)).data;
    emit("applied");
    await recent();
  } catch (e) { error.value = extractErrorMessage(e); }
  finally { busy.value = false; }
}
function example() {
  const sample = { version: 1, employees: [{ employeeId: "EXAMPLE1", name: "示例员工", department: "示例部门",
    position: "工程师", email: "", phone: "", joinDate: "2026-01-01", managerId: "" }] };
  const link = document.createElement("a");
  link.href = URL.createObjectURL(new Blob([JSON.stringify(sample,null,2)], {type:"application/json"}));
  link.download = "000000000000000001.json";
  link.click();
  URL.revokeObjectURL(link.href);
}
</script>

<style scoped>
.sync { margin-bottom: 18px; padding: 18px; font-size: 14px; line-height: 1.7 }
summary { font-weight: 600; cursor: pointer }
.controls { display: flex; align-items: center; gap: 12px; flex-wrap: wrap }
input { max-width: 100% }
ul { max-height: 220px; overflow: auto; padding-left: 18px }
h3 { margin-top: 18px; font-size: 14px }
</style>

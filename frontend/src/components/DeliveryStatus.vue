<template>
  <section class="surface deliveries">
    <div class="heading">
      <h2>业务事件投递</h2>
      <button class="secondary-btn" type="button" :disabled="busy" @click="load(page)">刷新</button>
    </div>
    <div class="channels">
      <span v-for="(label, key) in names" :key="key" :class="{ active: data?.enabled.includes(key) }">
        {{ label }} · {{ !data ? '待读取' : data.enabled.includes(key) ? '已配置' : '未配置' }}
      </span>
    </div>
    <p v-if="error" role="alert">{{ error }}</p>
    <p v-else-if="data && !data.items.length">暂无投递记录。配置通道后，新业务事件会在这里显示。</p>
    <article v-for="row in data?.items" :key="row.event_id">
      <div>
        <strong>{{ names[row.channel] }} · {{ row.reference_id }}</strong>
        <small>{{ row.event_type }} · {{ new Date(row.created_at).toLocaleString('zh-CN', { hour12: false }) }}</small>
        <small>事件编号 {{ row.event_id }}</small>
      </div>
      <div>
        <strong>{{ states[row.state] }} · {{ row.attempts }} 次</strong>
        <small>{{ row.outcome || '等待回执' }}</small>
        <button v-if="row.state === 'DEAD'" class="secondary-btn" :disabled="busy || !data?.enabled.includes(row.channel)" @click="retry(row)">重新投递</button>
      </div>
    </article>
    <footer v-if="page || data?.items.length === 30">
      <button class="secondary-btn" :disabled="busy || page === 0" @click="load(page-1)">上一页</button>
      第 {{ page + 1 }} 页
      <button class="secondary-btn" :disabled="busy || data?.items.length !== 30" @click="load(page+1)">下一页</button>
    </footer>
  </section>
</template>

<script setup lang="ts">
import { ref, onMounted, onUnmounted } from "vue";
import { http } from "../services/http";
import { extractErrorMessage } from "../services/enterpriseApi";

const names = { OA: "办公审批", FINANCE: "财务", MESSAGE: "消息" };
const states: Record<string,string> = { PENDING:"待投递", SENDING:"投递中", RETRY:"等待重试", DEAD:"已停止", DELIVERED:"已签收" };
type Row = { event_id:string; channel:keyof typeof names; reference_id:string; event_type:string; state:string; attempts:number; outcome:string|null; created_at:string };
const data = ref<{enabled:string[]; items:Row[]}>();
const error = ref("");
const busy = ref(false);
const page = ref(0);
async function load(next: number) {
  if (busy.value) return;
  busy.value = true;
  try {
    data.value = (await http.get("/admin/deliveries", { params: { page:next } })).data;
    page.value = next;
    error.value = "";
  } catch (e) { error.value = extractErrorMessage(e); }
  finally { busy.value = false; }
}
async function retry(row: Row) {
  if (busy.value || !window.confirm("将沿用原事件编号重试。请确认接收方按编号去重。")) return;
  busy.value = true;
  try { await http.post("/admin/deliveries/" + row.event_id + "/retry"); }
  catch (e) { error.value = extractErrorMessage(e); return; }
  finally { busy.value = false; }
  await load(page.value);
}
let timer: number;
onMounted(() => {
  load(0);
  timer = window.setInterval(() => { if (!document.hidden && !page.value) load(0); }, 10000);
});
onUnmounted(() => clearInterval(timer));
</script>

<style scoped>
.deliveries { padding: 20px; font-size: 14px; overflow-wrap: anywhere }
.heading, article, .channels, footer { display: flex; align-items: center; flex-wrap: wrap; gap: 10px; justify-content: space-between }
h2 { font-size: 17px; margin: 0 }
.channels, footer { justify-content: flex-start; margin: 14px 0 }
.channels span { padding: 5px 10px; border-radius: 6px; background: var(--surface-soft); font-size: 13px }
.channels .active { background: var(--success-soft); color: var(--success) }
article { border-top: 1px solid var(--line); padding: 12px 0 }
small, p { display: block; color: var(--muted); margin: 5px 0 }
</style>

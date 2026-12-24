<template>
  <section class="inbox" aria-label="工单进度">
    <header>
      <h2>{{ desk ? '服务台队列' : '我的工单' }}</h2>
      <button type="button" class="secondary-btn" :disabled="busy" @click="refresh()">刷新</button>
    </header>
    <p v-if="error" role="alert" class="error">{{ error }}</p>
    <p v-if="notice" role="status" class="success">{{ notice }}</p>
    <p v-if="!rows.length && !busy && !error" class="empty">本页暂无工单</p>
    <details v-for="item in rows" :key="item.ticket.id" class="surface">
      <summary>
        <strong>{{ item.ticket.title }}</strong>
        <span v-if="overdue(item)" class="late">响应超时</span>
        <span>{{ item.ticket.priority }} · {{ labels[item.ticket.status] }}</span>
        <small>{{ item.ticket.employeeName }} · {{ item.ticket.group }} · {{ item.ticket.id }}</small>
      </summary>
      <p>{{ item.ticket.description }}</p>
      <small>{{ format(item.ticket.submittedAt) }} 提交 · 首次响应期限 {{ format(item.due) }}</small>
      <ol>
        <li v-for="event in item.events" :key="event.id">
          <small>{{ format(event.time) }} · {{ event.actor }}</small>
          <div>{{ labels[event.action] }} {{ event.rating ? event.rating + ' 分' : '' }}　{{ event.note }}</div>
        </li>
      </ol>
      <footer v-if="item.actions.length">
        <button v-for="action in item.actions" :key="action" type="button" class="secondary-btn"
                :disabled="busy" @click="open(item, action)">{{ labels[action] }}</button>
      </footer>
    </details>
    <footer v-if="page || rows.length === 20">
      <button class="secondary-btn" :disabled="busy || !page" @click="refresh(page - 1)">上一页</button>
      第 {{ page + 1 }} 页
      <button class="secondary-btn" :disabled="busy || rows.length < 20" @click="refresh(page + 1)">下一页</button>
    </footer>
    <dialog ref="dialog" @close="selected = null">
      <form v-if="selected" @submit.prevent="submit">
        <h3>{{ labels[action] }} · {{ selected.ticket.title }}</h3>
        <label v-if="action === 'TRANSFER'">受理组
          <select v-model="group" required>
            <option value="" disabled>选择受理组</option>
            <option v-for="name in groups.filter(g => g !== selected?.ticket.group)" :key="name">{{ name }}</option>
          </select>
        </label>
        <label v-if="action === 'RATE'">满意度
          <select v-model.number="rating"><option v-for="n in 5" :key="n" :value="n">{{ n }} 分</option></select>
        </label>
        <label>处理说明{{ required ? '（必填）' : '（选填）' }}
          <textarea v-model.trim="note" :required="required" maxlength="450" rows="4"></textarea>
        </label>
        <p v-if="actionError" class="error" role="alert">{{ actionError }}</p>
        <footer>
          <button class="secondary-btn" type="button" :disabled="busy" @click="dialog?.close()">取消</button>
          <button class="primary-btn" :disabled="busy || (required && !note)">确认{{ labels[action] }}</button>
        </footer>
      </form>
    </dialog>
  </section>
</template>

<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref, watch } from "vue";
import { http } from "../services/http";
import { extractErrorMessage } from "../services/enterpriseApi";

interface Item {
  ticket: { id: string; title: string; description: string; status: string; group: string;
    priority: string; submittedAt: string; employeeName: string };
  events: { id: number; action: string; actor: string; note: string; rating: number | null; time: string }[];
  due: string;
  actions: string[];
  revision: number;
}
const props = defineProps<{ desk: boolean; submitted: boolean }>();
const labels: Record<string,string> = {
  SUBMITTED: "待接单", IN_PROGRESS: "处理中", RESOLVED: "待确认结果", CLOSED: "已关闭",
  CLAIM: "接单", TRANSFER: "转派", ESCALATE: "升级", RESOLVE: "反馈结果", REOPEN: "重新处理",
  CLOSE: "关闭工单", RATE: "评价", OVERDUE: "超时催办"
};
const groups = ["HR 服务台", "财务服务台", "行政服务台", "IT 服务台", "综合服务台"];
const rows = ref<Item[]>([]);
const page = ref(0);
const busy = ref(false);
const error = ref("");
const notice = ref("");
const selected = ref<Item | null>(null);
const action = ref("");
const note = ref("");
const group = ref("");
const rating = ref(5);
const actionError = ref("");
const dialog = ref<HTMLDialogElement>();
const required = computed(() => ["TRANSFER", "RESOLVE", "REOPEN", "ESCALATE"].includes(action.value));
const format = (time: string) => time.replace("T", " ").slice(0,16);
const overdue = (row: Item) => row.ticket.status === "SUBMITTED" &&
  row.events.some(e => e.action === "OVERDUE") && !row.events.some(e => e.action === "CLAIM");

async function refresh(next = page.value) {
  if (busy.value) return;
  busy.value = true;
  error.value = "";
  try {
    const { data } = await http.get<Item[]>("/tickets", { params: { page: next } });
    const changed = data.find(row => rows.value.some(old => old.ticket.id === row.ticket.id && old.revision !== row.revision));
    if (changed) notice.value = changed.ticket.title + " · " + labels[changed.events[changed.events.length - 1].action];
    rows.value = data;
    page.value = next;
  } catch (cause) {
    error.value = extractErrorMessage(cause);
  } finally {
    busy.value = false;
  }
}
function open(row: Item, event: string) {
  selected.value = row;
  action.value = event;
  group.value = note.value = actionError.value = "";
  rating.value = 5;
  dialog.value?.showModal();
}
async function submit() {
  if (!selected.value || busy.value) return;
  busy.value = true;
  const item = selected.value;
  try {
    const { data } = await http.post<Item>("/tickets/" + encodeURIComponent(item.ticket.id) + "/events", {
      action: action.value, note: note.value, group: group.value, rating: rating.value, revision: item.revision
    });
    rows.value = rows.value.map(row => row.ticket.id === data.ticket.id ? data : row);
    notice.value = data.ticket.title + " · " + labels[action.value] + "成功";
    dialog.value?.close();
  } catch (cause) {
    actionError.value = extractErrorMessage(cause);
  } finally {
    busy.value = false;
  }
}
let timer: number;
onMounted(() => {
  refresh();
  timer = window.setInterval(() => { if (!document.hidden && !selected.value) refresh(); }, 30000);
});
onUnmounted(() => clearInterval(timer));
watch(() => props.submitted, done => { if (done) refresh(0); });
</script>

<style scoped>
.inbox { margin-top: 28px; display: grid; gap: 12px; overflow-wrap: anywhere }
header, footer { display: flex; gap: 10px; align-items: center; flex-wrap: wrap }
header { justify-content: space-between }
h2 { font-size: 18px; margin: 0 }
details { padding: 16px 20px }
summary { cursor: pointer; line-height: 1.8 }
summary span { float: right; margin-left: 10px; font-size: 13px; font-weight: 600 }
small { display: block; color: var(--muted); font-size: 12px }
.late { color: var(--danger) }
ol { list-style: none; padding: 0 }
li { border-left: 2px solid var(--accent); padding-left: 14px; margin: 14px 0; line-height: 1.7 }
dialog { width: min(430px, 92vw); border: 0; border-radius: 14px; padding: 22px; color: inherit }
dialog::backdrop { background: rgb(20 36 32 / 42%) }
form, label { display: grid; gap: 12px }
select, textarea { border: 1px solid var(--line-strong); padding: 9px; border-radius: 8px; font: inherit }
</style>

<template>
  <section class="knowledge-library surface" :aria-busy="busy">
    <header class="library-header">
      <div><h2>制度文档</h2><p>{{ documents.length }} 个已上传文档</p></div>
      <div class="library-actions">
        <button type="button" class="secondary-btn" :disabled="busy" @click="refreshDocuments()">
          <RefreshCw :size="15" :class="{ spinning: loading }" aria-hidden="true" />刷新列表
        </button>
        <button type="button" class="secondary-btn" :disabled="busy" @click="reloadIndex">
          <RotateCcw :size="15" :class="{ spinning: reloading }" aria-hidden="true" />重建检索索引
        </button>
      </div>
    </header>

    <label class="scope">上传可见范围
      <select v-model="audience" :disabled="busy">
        <option value="">沿用原范围，新文档全员可见</option>
        <option v-for="(label, key) in labels" :key="key" :value="key">{{ label }}</option>
      </select>
    </label>
    <p class="library-help">同名上传会生成新版本，管理员可查看所有文档。全员文档也可通过只读工具检索。</p>
    <input ref="fileInput" hidden type="file" accept=".md" multiple @change="onFileSelect" />
    <button class="drop-area" type="button" :class="{ dragging: isDragging }" :disabled="busy"
      @click="fileInput?.click()" @dragover.prevent="isDragging = true" @dragleave.prevent="isDragging = false" @drop.prevent="onDrop">
      <span class="upload-icon"><Upload :size="18" aria-hidden="true" /></span>
      <span><strong>{{ uploadingFile ? `正在上传 ${uploadingFile}` : "上传制度文档" }}</strong><small>拖放文件到这里，或点击选择 · 仅支持 .md，最大 10 MB</small></span>
      <span v-if="uploadingFile" class="progress-spinner" aria-label="正在上传"></span>
    </button>

    <p v-if="message" :class="['notice', messageType]" role="status">{{ message }}</p>
    <div class="document-list">
      <p v-if="!documents.length && !loading" class="empty-state">还没有上传的 Markdown 文档。</p>
      <article v-for="doc in documents" :key="doc" class="document-row">
        <span class="file-mark"><FileText :size="17" aria-hidden="true" /></span>
        <span class="doc-name" :title="doc">{{ doc }}<small>{{ labels[latest.get(doc)?.audience ?? "ALL"] }} · {{ latest.has(doc) ? "版本 " + latest.get(doc)?.revision : "本地文件" }}</small></span>
        <button type="button" class="delete-button" :aria-label="`删除 ${doc}`" :disabled="busy" @click="onDelete(doc)">
          <LoaderCircle v-if="deleting === doc" :size="15" class="spinning" aria-hidden="true" />
          <Trash2 v-else :size="15" aria-hidden="true" />
        </button>
      </article>
    </div>
    <details v-if="history.length" class="versions">
      <summary>版本记录与恢复（{{ history.length }}）</summary>
      <p>删除后保留历史。恢复会创建新版本，取历史和当前可见范围的交集。</p>
      <div v-for="v in history" :key="v.revision" class="version">
        <span>{{ v.filename }} · {{ v.deleted ? "已删除" : "版本 " + v.revision }}
          <small>{{ labels[v.audience] }} · {{ v.author }} · {{ v.publishedAt.replace("T", " ") }}</small>
        </span>
        <button v-if="!v.deleted && latest.get(v.filename)?.revision !== v.revision" type="button"
          :disabled="busy" class="secondary-btn" @click="restore(v)">恢复</button>
      </div>
    </details>
  </section>
</template>

<script setup lang="ts">
import { computed, onMounted, ref } from "vue";
import { FileText, LoaderCircle, RefreshCw, RotateCcw, Trash2, Upload } from "@lucide/vue";
import { type DocumentRevision, restoreDocument, deleteDocument, extractErrorMessage, listDocuments, reloadKnowledgeBase, uploadDocument } from "../services/enterpriseApi";

const audience = ref("");
const labels = { ALL: "全员", HR: "人力资源", FINANCE: "财务", ADMIN: "仅管理员" };
const history = ref<DocumentRevision[]>([]);
const latest = computed(() => new Map(history.value.slice().reverse().map(v => [v.filename, v])));
async function restore(v: DocumentRevision) {
  const current = latest.value.get(v.filename)?.audience ?? "ALL";
  const restored = current === "ALL" ? v.audience : v.audience === "ALL" || v.audience === current ? current : "ADMIN";
  if (!window.confirm(`恢复 ${v.filename} 的版本 ${v.revision}？恢复后可见范围为${labels[restored]}。`)) return;
  reloading.value = true;
  try {
    const result = await restoreDocument(v);
    await refreshDocuments(result.message);
  } catch (error) {
    showMessage(extractErrorMessage(error), "error");
  } finally {
    reloading.value = false;
  }
}
const loading = ref(false);
const reloading = ref(false);
const deleting = ref("");
const uploadingFile = ref("");
const busy = computed(() => Boolean(loading.value || reloading.value || deleting.value || uploadingFile.value));
const isDragging = ref(false);
const documents = ref<string[]>([]);
const message = ref("");
const messageType = ref<"success" | "error">("success");
const fileInput = ref<HTMLInputElement | null>(null);

onMounted(refreshDocuments);

async function refreshDocuments(feedback = "", type: "success" | "error" = "success"): Promise<void> {
  if (loading.value) return;
  loading.value = true;
  message.value = "";
  try {
    const result = await listDocuments();
    documents.value = result.documents;
    history.value = result.history || [];
    showMessage(feedback, type);
  } catch (error) {
    showMessage(`${feedback}获取文档列表失败，${extractErrorMessage(error)}`, "error");
  } finally {
    loading.value = false;
  }
}

function showMessage(text: string, type: "success" | "error"): void {
  message.value = text;
  messageType.value = type;
}

async function onDrop(event: DragEvent): Promise<void> {
  isDragging.value = false;
  const files = event.dataTransfer?.files;
  if (files?.length) await uploadFiles(Array.from(files));
}

async function onFileSelect(event: Event): Promise<void> {
  const input = event.target as HTMLInputElement;
  const files = input.files ? Array.from(input.files) : [];
  if (files.length) await uploadFiles(files);
  input.value = "";
}

async function uploadFiles(files: File[]): Promise<void> {
  if (busy.value) return;
  const results: string[] = [];
  let failed = false;
  for (const file of files) {
    if (!file.name.toLowerCase().endsWith(".md")) {
      results.push(`${file.name} 格式不受支持，请上传 Markdown（.md）文件。`);
      failed = true;
      continue;
    }
    if (file.size > 10 * 1024 * 1024) {
      results.push(`${file.name} 超过 10 MB 上传限制。`);
      failed = true;
      continue;
    }

    uploadingFile.value = file.name;
    message.value = "";
    try {
      const result = await uploadDocument(file, audience.value);
      if (!result.success) throw new Error(result.message || "上传失败");
      results.push(`${file.name} ${result.message}（${result.chunks ?? 0} 个片段）`);
    } catch (error) {
      results.push(`${file.name} 上传失败，${extractErrorMessage(error)}`);
      failed = true;
    } finally {
      uploadingFile.value = "";
    }
  }
  await refreshDocuments(results.join(" "), failed ? "error" : "success");
}

async function reloadIndex(): Promise<void> {
  if (reloading.value) return;
  reloading.value = true;
  message.value = "";
  try {
    const result = await reloadKnowledgeBase();
    if (!result.success) throw new Error(result.message);
    await refreshDocuments(result.message || "制度检索索引已重建。");
  } catch (error) {
    showMessage(`重建检索索引失败，${extractErrorMessage(error)}`, "error");
  } finally {
    reloading.value = false;
  }
}

async function onDelete(filename: string): Promise<void> {
  if (!window.confirm(`确定删除“${filename}”吗？`)) return;
  deleting.value = filename;
  message.value = "";
  try {
    const result = await deleteDocument(filename);
    if (!result.success) throw new Error(result.message || "删除失败");
    await refreshDocuments(result.message);
  } catch (error) {
    showMessage(`删除失败，${extractErrorMessage(error)}`, "error");
  } finally {
    deleting.value = "";
  }
}
</script>

<style scoped>
.knowledge-library { padding: 19px; color: var(--ink); }
.library-header, .library-actions { display: flex; align-items: center; justify-content: space-between; gap: 10px; }
.library-header h2 { margin: 0; color: var(--ink); font-size: 15px; font-weight: 650; }
.library-header p, .library-help { margin: 5px 0 0; color: var(--muted); font-size: 11px; line-height: 1.6; }
.library-actions { flex-wrap: wrap; justify-content: flex-end; }
.library-actions button { font-size: 11px; }
.library-help { margin: 13px 0; }
.drop-area { display: flex; position: relative; width: 100%; min-height: 66px; align-items: center; gap: 12px; padding: 13px; border: 1px dashed var(--line-strong); border-radius: 9px; color: var(--muted); background: var(--surface-soft); text-align: left; cursor: pointer; }
.drop-area:hover, .drop-area.dragging { border-color: var(--accent); background: var(--primary-soft); }
.drop-area:disabled { opacity: .65; cursor: progress; }
.upload-icon, .file-mark { display: grid; width: 34px; height: 34px; flex: 0 0 34px; place-items: center; border-radius: 8px; color: var(--primary); background: var(--accent-soft); }
.drop-area strong, .drop-area small { display: block; }
.drop-area strong { color: var(--ink-secondary); font-size: 12px; font-weight: 610; }
.drop-area small { margin-top: 4px; color: var(--muted); font-size: 10px; line-height: 1.45; }
.progress-spinner { width: 16px; height: 16px; margin-left: auto; border: 2px solid var(--line-strong); border-top-color: var(--primary); border-radius: 50%; animation: spin 1s linear infinite; }
.notice { margin: 13px 0 0; padding: 9px 11px; border-radius: 7px; font-size: 11px; line-height: 1.6; overflow-wrap: anywhere; }
.notice.success { color: var(--success); background: var(--success-soft); }
.notice.error { color: var(--danger); background: var(--danger-soft); }
.document-list { display: grid; gap: 6px; max-height: 470px; margin-top: 12px; overflow: auto; }
.document-row { display: flex; min-width: 0; align-items: center; gap: 10px; padding: 8px 9px; border: 1px solid var(--line); border-radius: 8px; background: var(--surface); }
.file-mark { width: 29px; height: 29px; flex-basis: 29px; color: var(--muted); background: var(--surface-soft); }
.doc-name { flex: 1; min-width: 0; overflow: hidden; color: var(--ink-secondary); font-size: 11px; text-overflow: ellipsis; white-space: nowrap; }
.delete-button { display: grid; width: 30px; height: 30px; flex: 0 0 30px; place-items: center; border: 0; border-radius: 7px; color: var(--muted); background: transparent; cursor: pointer; }
.delete-button:hover:not(:disabled) { color: var(--danger); background: var(--danger-soft); }
.delete-button:disabled { opacity: .5; cursor: wait; }
.empty-state { margin: 0; padding: 24px 10px; color: var(--muted); font-size: 12px; text-align: center; }
.spinning { animation: spin 1s linear infinite; }
@keyframes spin { to { transform: rotate(360deg); } }
@media (max-width: 640px) { .library-header { align-items: flex-start; flex-direction: column; } .library-actions { justify-content: flex-start; } }
@media (prefers-reduced-motion: reduce) { .spinning, .progress-spinner { animation: none; } }
select { padding: 7px; border-radius: 6px; border: 1px solid var(--line-strong); font: inherit; background: var(--surface) }
.scope, .version { display: flex; align-items: center; gap: 12px; font-size: 14px; flex-wrap: wrap }
.versions { margin-top: 18px; font-size: 14px }
summary { cursor: pointer; font-weight: 600 }
.version { justify-content: space-between; padding: 12px 0; border-top: 1px solid var(--line); overflow-wrap: anywhere }
.version small, .doc-name small { display: block; color: var(--muted); font-weight: 400; margin-top: 4px }
</style>

<template>
  <div class="knowledge-answer">
    <div class="answer-body" v-html="answer"></div>
    <details v-if="citations?.length" class="sources">
      <summary><Files :size="14" aria-hidden="true" /> 查看 {{ citations.length }} 条参考来源</summary>
      <p v-if="searchStrategy || retrievalTimeMs != null" class="retrieval">
        {{ searchStrategy }} <span v-if="retrievalTimeMs != null">检索耗时 {{ retrievalTimeMs }} ms</span>
      </p>
      <p v-if="rewrittenQuery" class="retrieval">检索词 {{ rewrittenQuery }}</p>
      <article v-for="(source, index) in citations" :key="`${source.sourceFile}-${index}`">
        <header>
          <strong>{{ source.sourceFile }}<template v-if="source.chunkIndex != null"> · 片段 {{ source.chunkIndex + 1 }}</template></strong>
          <span title="相对于本次排名第一的片段">相对相关度 {{ Math.round(Math.min(1, Math.max(0, source.score)) * 100) }}%</span>
        </header>
        <p>{{ source.content || source.highlight }}</p>
      </article>
    </details>
    <p v-else-if="showMissingSources" class="missing">本次回答没有可展示的制度来源。</p>
  </div>
</template>

<script setup lang="ts">
import { computed } from "vue";
import { Files } from "@lucide/vue";
import DOMPurify from "dompurify";
import { marked } from "marked";
import type { GatewayCitation } from "../types/enterprise";

const props = defineProps<{
  content: string;
  citations?: GatewayCitation[];
  rewrittenQuery?: string | null;
  searchStrategy?: string | null;
  retrievalTimeMs?: number | null;
  showMissingSources?: boolean;
}>();

const answer = computed(() => {
  const html = marked.parse(props.content || "", { async: false, breaks: true }) as string;
  return DOMPurify.sanitize(html);
});
</script>

<style scoped>
.answer-body {
  color: var(--ink-secondary);
  font-size: 13px;
  line-height: 1.85;
  overflow-wrap: anywhere;
  word-break: break-word;
  overflow-x: auto;
}
.answer-body :deep(p) { margin: 0 0 10px; }
.answer-body :deep(p:last-child), .answer-body :deep(ul:last-child), .answer-body :deep(ol:last-child) { margin-bottom: 0; }
.answer-body :deep(ul), .answer-body :deep(ol) { padding-left: 21px; }
.answer-body :deep(code) { padding: 2px 4px; border-radius: 4px; background: var(--surface-soft); font-size: .92em; }
.answer-body :deep(img) { max-width: 100%; }
.sources { margin-top: 12px; border-top: 1px solid var(--line); color: var(--ink-secondary); font-size: 12px; overflow-wrap: anywhere; }
.sources summary { display: flex; align-items: center; gap: 6px; padding: 10px 0 4px; color: var(--primary); cursor: pointer; }
.sources article { margin-top: 7px; padding: 9px 11px; border-radius: 7px; background: var(--surface-soft); }
.sources header { display: flex; gap: 8px; justify-content: space-between; }
.sources article span { color: var(--primary); }
.sources p, .missing { margin: 6px 0 0; color: var(--muted); font-size: 12px; line-height: 1.7; white-space: pre-wrap; }
.retrieval span { margin-left: 6px; }
</style>

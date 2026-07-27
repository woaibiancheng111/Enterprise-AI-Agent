<template>
  <article class="knowledge-answer">
    <header>
      <span class="answer-icon" aria-hidden="true">
        <BookOpenText :size="18" :stroke-width="2" />
      </span>
      <div>
        <span>企业知识库</span>
        <strong>知识助手回答</strong>
      </div>
      <span class="grounded-badge">已检索</span>
    </header>

    <div class="answer-content" v-html="renderMarkdown(response.content)"></div>

    <details v-if="response.citations?.length" class="sources">
      <summary>
        <span><Files :size="15" /> {{ response.citations.length }} 条参考依据</span>
        <small>{{ retrievalSummary }}</small>
      </summary>
      <p v-if="response.rewrittenQuery" class="rewritten-query">
        检索表达：{{ response.rewrittenQuery }}
      </p>
      <div class="source-list">
        <article v-for="citation in response.citations" :key="`${citation.sourceFile}-${citation.highlight}`">
          <div>
            <strong>{{ citation.sourceFile }}</strong>
            <span title="本次检索候选集内的相对相关度，最高一条为 100%">{{ formatScore(citation.score) }}</span>
          </div>
          <p>{{ citation.highlight }}</p>
        </article>
      </div>
    </details>

    <footer v-else>
      <CircleAlert :size="14" />
      <span>当前回答没有可展示的知识库依据，请谨慎核验。</span>
    </footer>
  </article>
</template>

<script setup lang="ts">
import { computed } from "vue";
import { BookOpenText, CircleAlert, Files } from "@lucide/vue";
import DOMPurify from "dompurify";
import { marked } from "marked";
import type { GatewayToolResponse } from "../types/enterprise";

const props = defineProps<{
  response: GatewayToolResponse;
}>();

marked.setOptions({ gfm: true, breaks: true });

const retrievalSummary = computed(() => {
  const strategy = props.response.searchStrategy || "hybrid";
  const elapsed = props.response.retrievalTimeMs;
  return elapsed == null ? strategy : `${strategy} · ${elapsed} ms`;
});

function renderMarkdown(markdown: string): string {
  return DOMPurify.sanitize(marked.parse(markdown || "") as string);
}

function formatScore(score: number): string {
  return `${Math.round(Math.min(1, Math.max(0, score)) * 100)}%`;
}
</script>

<style scoped>
.knowledge-answer {
  border-left: 3px solid #2c7651;
  background: #ffffff;
  padding: 16px 18px;
}

.knowledge-answer > header {
  display: grid;
  grid-template-columns: 34px minmax(0, 1fr) auto;
  align-items: center;
  gap: 10px;
}

.answer-icon {
  display: grid;
  width: 34px;
  height: 34px;
  place-items: center;
  border-radius: 50%;
  color: #176641;
  background: #e9f4ed;
}

.knowledge-answer header div > span,
.knowledge-answer header div > strong {
  display: block;
}

.knowledge-answer header div > span {
  color: #778279;
  font-size: 10px;
  font-weight: 800;
}

.knowledge-answer header div > strong {
  margin-top: 2px;
  color: #1d2821;
  font-size: 14px;
}

.grounded-badge {
  border-radius: 4px;
  color: #176641;
  background: #e8f3eb;
  padding: 4px 7px;
  font-size: 10px;
  font-weight: 800;
}

.answer-content {
  margin-top: 14px;
  color: #2f3a33;
  font-size: 13px;
  line-height: 1.72;
}

.answer-content :deep(p) {
  margin: 0 0 9px;
}

.answer-content :deep(p:last-child) {
  margin-bottom: 0;
}

.answer-content :deep(ul),
.answer-content :deep(ol) {
  margin: 7px 0;
  padding-left: 20px;
}

.answer-content :deep(code) {
  border-radius: 3px;
  color: #145f3d;
  background: #edf3ee;
  padding: 2px 4px;
  font-family: "Cascadia Code", Consolas, monospace;
}

.sources {
  margin-top: 15px;
  border-top: 1px solid #e0e7e1;
  padding-top: 12px;
}

.sources summary {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  color: #4f5d54;
  font-size: 11px;
  font-weight: 700;
  cursor: pointer;
}

.sources summary > span {
  display: inline-flex;
  align-items: center;
  gap: 6px;
}

.sources summary small {
  color: #78837b;
  font-family: "Cascadia Code", Consolas, monospace;
  font-size: 9px;
  font-weight: 600;
}

.rewritten-query {
  margin: 10px 0 0;
  color: #647168;
  font-size: 11px;
}

.source-list {
  display: grid;
  margin-top: 9px;
  border-top: 1px solid #e6eae6;
}

.source-list article {
  border-bottom: 1px solid #e6eae6;
  padding: 9px 0;
}

.source-list article > div {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
}

.source-list strong,
.source-list span {
  font-size: 10px;
}

.source-list span {
  color: #176641;
  font-family: "Cascadia Code", Consolas, monospace;
  font-weight: 800;
}

.source-list p {
  margin: 5px 0 0;
  color: #59665e;
  font-size: 11px;
  line-height: 1.5;
}

.knowledge-answer > footer {
  display: flex;
  align-items: center;
  gap: 6px;
  margin-top: 14px;
  border-top: 1px solid #eadfca;
  color: #785b2e;
  padding-top: 11px;
  font-size: 11px;
}

@media (max-width: 560px) {
  .sources summary {
    align-items: flex-start;
    flex-direction: column;
  }
}
</style>

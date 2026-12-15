<template>
  <section class="knowledge-workspace">
    <header class="page-heading"><div><h1>知识库管理</h1><p>管理企业制度文档，并在需要时重建检索索引。</p></div></header>
    <KnowledgeBaseUpload />
  </section>
</template>

<script setup lang="ts">
import KnowledgeBaseUpload from "../components/KnowledgeBaseUpload.vue";
import type { UserProfile } from "../types/enterprise";

defineProps<{ user: UserProfile }>();
</script>

<style scoped>
.knowledge-workspace { min-width: 0; }
</style>

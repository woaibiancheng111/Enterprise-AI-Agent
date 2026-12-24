<template>
  <section class="policies surface">
    <header>
      <h2><ShieldCheck :size="16" aria-hidden="true" />工具策略</h2>
      <button class="refresh" type="button" title="刷新工具策略" aria-label="刷新工具策略" :disabled="loading" @click="refresh">
        <RefreshCw :size="14" aria-hidden="true" />
      </button>
    </header>
    <p v-if="error" role="alert" class="error">{{ error }}</p>
    <p v-else-if="!policies.length">{{ loading ? '正在读取策略…' : '暂无可用策略' }}</p>
    <details v-for="policy in policies" :key="policy.code">
      <summary>
        <span>{{ policy.name }}</span>
        <small :class="policy.riskLevel.toLowerCase()">{{ riskLabel(policy.riskLevel) }}</small>
      </summary>
      <p>{{ policy.rule }}</p>
      <code>{{ policy.tools }}</code>
      <p>{{ policy.decisionFlow }}</p>
      <p v-if="policy.confirmationRequired" class="high">执行前需要确认</p>
    </details>
  </section>
</template>

<script setup lang="ts">
import { onMounted, ref } from "vue";
import { RefreshCw, ShieldCheck } from "@lucide/vue";
import { extractErrorMessage, listGatewayPolicies } from "../services/enterpriseApi";
import type { GatewayPolicyCard } from "../types/enterprise";
import { riskLabel } from "../utils/audit";

const policies = ref<GatewayPolicyCard[]>([]);
const error = ref("");
const loading = ref(false);

onMounted(refresh);

async function refresh() {
  if (loading.value) return;
  loading.value = true;
  error.value = "";
  try {
    policies.value = await listGatewayPolicies();
  } catch (cause) {
    error.value = extractErrorMessage(cause);
  } finally {
    loading.value = false;
  }
}
</script>

<style scoped>
.policies { padding: 10px 16px 7px; font-size: 12px; overflow-wrap: anywhere; }
header, h2, summary { display: flex; align-items: center; gap: 6px; }
header { justify-content: space-between; margin-bottom: 5px; }
.policies h2 { font-size: 14px; }
.refresh { display: grid; place-items: center; padding: 8px; border: 0; background: transparent; color: var(--muted); cursor: pointer; }
details { border-top: 1px solid var(--line); }
summary { padding: 11px 0; color: var(--ink-secondary); cursor: pointer; }
summary::before { content: '›'; transition: transform .15s; }
details[open] summary::before { transform: rotate(90deg); }
small { margin-left: auto; color: var(--success); font-weight: 620; }
.medium { color: var(--warning); }
.high { color: var(--danger); }
p, code { margin: 0 0 9px; color: var(--muted); line-height: 1.6; }
code { display: block; padding: 6px; border-radius: 5px; background: var(--surface-soft); font-size: 11px; }
</style>

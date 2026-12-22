<template>
  <div v-if="currentUser" class="workspace-shell" @keydown.esc="menuOpen = false">
    <aside class="sidebar" :class="{ 'sidebar-open': menuOpen }">
      <RouterLink class="brand" :to="{ name: 'assistant' }" @click="menuOpen = false">
        <span class="brand-mark" aria-hidden="true"><i></i><i></i><i></i></span>
        <span><strong>企业服务台</strong><small>员工服务与管理</small></span>
      </RouterLink>

      <nav class="navigation" aria-label="工作区导航">
        <p class="nav-heading">工作区</p>
        <RouterLink class="nav-link" :class="{ 'section-active': route.name === 'policy' }" :to="{ name: 'assistant' }" @click="menuOpen = false">
          <MessageSquareText :size="18" :stroke-width="1.7" aria-hidden="true" />
          <span>AI 助手</span>
        </RouterLink>
        <RouterLink v-if="can('EMPLOYEE_SELF_SERVICE')" class="nav-link" :to="{ name: 'people' }" @click="menuOpen = false">
          <UserRound :size="18" :stroke-width="1.7" aria-hidden="true" />
          <span>{{ can('EMPLOYEE_DIRECTORY_READ') ? "员工服务" : "个人服务" }}</span>
        </RouterLink>
        <RouterLink v-if="can('EMPLOYEE_SELF_SERVICE')" class="nav-link" :to="{ name: 'tickets' }" @click="menuOpen = false">
          <Headset :size="18" :stroke-width="1.7" aria-hidden="true" />
          <span>服务工单</span>
        </RouterLink>

        <template v-if="can('AUDIT_READ')">
          <p class="nav-heading secondary-heading">管理</p>
          <RouterLink v-if="can('WORKFLOW_MANAGE')" class="nav-link" :to="{ name: 'approvals' }" @click="menuOpen = false">
            <ClipboardCheck :size="18" :stroke-width="1.7" aria-hidden="true" />
            <span>申请审批</span>
          </RouterLink>
          <RouterLink class="nav-link" :to="{ name: 'operations' }" @click="menuOpen = false">
            <ChartNoAxesCombined :size="18" :stroke-width="1.7" aria-hidden="true" />
            <span>{{ auditTitle }}</span>
          </RouterLink>
          <RouterLink v-if="can('USER_MANAGE')" class="nav-link" :to="{ name: 'users' }" @click="menuOpen = false">
            <UsersRound :size="18" :stroke-width="1.7" aria-hidden="true" />
            <span>账号管理</span>
          </RouterLink>
          <RouterLink v-if="can('KNOWLEDGE_MANAGE')" class="nav-link" :to="{ name: 'knowledge' }" @click="menuOpen = false">
            <BookOpenText :size="18" :stroke-width="1.7" aria-hidden="true" />
            <span>知识库管理</span>
          </RouterLink>
          <RouterLink v-if="can('USER_MANAGE')" class="nav-link" :to="{ name: 'integrations' }" @click="menuOpen = false">
            <Blocks :size="18" :stroke-width="1.7" aria-hidden="true" />
            <span>系统集成</span>
          </RouterLink>
        </template>
      </nav>

      <div class="sidebar-footer">
        <div class="user-chip">
          <span class="avatar" aria-hidden="true">{{ currentUser.displayName.slice(0, 1) }}</span>
          <span class="user-identity"><strong>{{ currentUser.displayName }}</strong><small>{{ roleLabel }}</small></span>
        </div>
        <button class="logout-button" type="button" title="退出登录" aria-label="退出登录" @click="logout">
          <LogOut :size="17" :stroke-width="1.8" aria-hidden="true" />
        </button>
      </div>
    </aside>

    <div v-if="menuOpen" class="mobile-scrim" @click="menuOpen = false"></div>

    <main class="main-area">
      <header class="topbar">
        <button class="menu-toggle" type="button" aria-label="打开导航菜单" @click="menuOpen = !menuOpen">
          <Menu v-if="!menuOpen" :size="20" aria-hidden="true" />
          <X v-else :size="20" aria-hidden="true" />
        </button>
        <div class="breadcrumb">
          <span>工作区</span><ChevronRight :size="14" aria-hidden="true" /><strong>{{ pageTitle }}</strong>
        </div>
        <button type="button" :class="['service-state', health]" :disabled="health === 'checking'" title="刷新服务状态" @click="refreshHealth">
          <span></span>{{ healthLabel }}
          <RefreshCw :size="12" aria-hidden="true" />
        </button>
        <span class="topbar-account">{{ currentUser.displayName }}</span>
      </header>

      <section class="page-content" ref="pageContent">
        <RouterView v-slot="{ Component }">
          <KeepAlive include="AgentWorkbench">
            <component :is="Component" v-if="Component" :key="route.name" :user="currentUser" />
          </KeepAlive>
        </RouterView>
      </section>
    </main>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, provide, ref, watch } from "vue";
import { useRoute, useRouter, RouterLink, RouterView } from "vue-router";
import {
  BookOpenText,
  Blocks,
  ChartNoAxesCombined,
  ChevronRight,
  ClipboardCheck,
  Headset,
  LogOut,
  Menu,
  MessageSquareText,
  RefreshCw,
  UserRound,
  UsersRound,
  X
} from "@lucide/vue";
import { checkHealth, clearAuthToken } from "../services/enterpriseApi";
import { currentUser, setCurrentUser } from "../services/session";
import type { AccessPermission } from "../types/enterprise";

const route = useRoute();
const router = useRouter();
const menuOpen = ref(false);
const pageContent = ref<HTMLElement | null>(null);

const health = ref<"online" | "offline" | "checking">("checking");
const service = ref<Awaited<ReturnType<typeof checkHealth>> | null>(null);
provide("demo", computed(() => service.value?.demo));
const healthLabel = computed(() => {
  if (health.value === "checking") return "检测中…";
  if (health.value === "offline" || !service.value) return "服务连接异常";
  if (service.value.demo) return "演示环境 · 原文检索";
  return service.value.searchMode === "hybrid" ? "业务库在线 · 混合检索" : "业务库在线";
});
const auditTitle = computed(() => currentUser.value?.role === "HR" ? "运营与审计" : "全局审计");
const roleLabel = computed(() => ({ EMPLOYEE: "员工", MANAGER: "部门主管", DIRECTOR: "部门总监", FINANCE: "财务复核", HR_LEAD: "HR 负责人", HR: "人力资源", ADMIN: "系统管理员" }[currentUser.value?.role || ""] || "用户"));
const pageTitle = computed(() => {
  if (route.name === "people" && can("EMPLOYEE_DIRECTORY_READ")) return "员工服务";
  if (route.name === "operations") return auditTitle.value;
  return route.meta.title;
});

function can(permission: AccessPermission): boolean {
  return currentUser.value?.permissions.includes(permission) ?? false;
}

onMounted(refreshHealth);

async function refreshHealth() {
  health.value = "checking";
  try {
    const result = await checkHealth();
    service.value = result;
    health.value = result.status === "UP" ? "online" : "offline";
  } catch {
    health.value = "offline";
  }
}

watch(() => route.path, () => {
  menuOpen.value = false;
  pageContent.value?.scrollTo(0, 0);
});

async function logout(): Promise<void> {
  clearAuthToken();
  setCurrentUser(null);
  menuOpen.value = false;
  await router.replace({ name: "login" });
}
</script>

<style scoped>
.workspace-shell { display: grid; grid-template-columns: 250px minmax(0, 1fr); width: 100%; height: 100dvh; min-height: 560px; overflow: hidden; background: #f5f7fa; }
.sidebar { z-index: 10; display: flex; flex-direction: column; min-width: 0; min-height: 0; overflow-y: auto; padding: 22px 16px 14px; border-right: 1px solid #e4e9f0; background: #fff; }
.brand { display: flex; align-items: center; gap: 11px; padding: 1px 8px 24px; color: var(--ink); text-decoration: none; }
.brand-mark { display: flex; width: 35px; height: 35px; align-items: flex-end; gap: 3px; padding: 8px; border-radius: 10px; background: #eaf0ff; }
.brand-mark i { flex: 1; border-radius: 3px; background: var(--blue); }
.brand-mark i:nth-child(1) { height: 42%; opacity: .6; }
.brand-mark i:nth-child(2) { height: 70%; opacity: .8; }
.brand-mark i:nth-child(3) { height: 100%; }
.brand strong, .brand small { display: block; }
.brand strong { font-size: 14px; font-weight: 680; }
.brand small { margin-top: 4px; color: var(--muted); font-size: 11px; }
.navigation { display: grid; align-content: start; gap: 4px; }
.nav-heading { margin: 9px 10px 6px; color: #8a96a8; font-size: 11px; font-weight: 650; }
.secondary-heading { margin-top: 25px; }
.nav-link { display: flex; min-height: 42px; align-items: center; gap: 11px; padding: 0 11px; border-radius: 8px; color: #5e6d82; font-size: 13px; text-decoration: none; transition: color .14s ease, background .14s ease; }
.nav-link:hover { color: #294c8e; background: #f4f7fc; }
.nav-link.router-link-exact-active, .nav-link.section-active { color: #235bd6; background: #edf3ff; font-weight: 620; }
.sidebar-footer { display: flex; align-items: center; justify-content: space-between; gap: 8px; margin-top: auto; padding: 13px 3px 0; border-top: 1px solid #edf0f5; }
.user-chip { display: flex; min-width: 0; align-items: center; gap: 9px; }
.avatar { display: grid; width: 34px; height: 34px; flex: 0 0 34px; place-items: center; border-radius: 50%; color: #23477f; background: #e7efff; font-size: 13px; font-weight: 650; }
.user-identity { display: block; min-width: 0; }
.user-identity strong, .user-identity small { display: block; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.user-identity strong { max-width: 126px; color: var(--ink); font-size: 12px; font-weight: 610; }
.user-identity small { margin-top: 4px; color: var(--muted); font-size: 11px; }
.logout-button, .menu-toggle { display: grid; width: 36px; height: 36px; flex: 0 0 auto; place-items: center; border: 0; border-radius: 8px; color: #75839a; background: transparent; cursor: pointer; }
.logout-button:hover, .menu-toggle:hover { color: var(--blue); background: #edf3ff; }
.main-area { display: grid; min-width: 0; min-height: 0; grid-template-rows: 54px minmax(0, 1fr); }
.topbar { display: flex; align-items: center; gap: 12px; padding: 0 30px; border-bottom: 1px solid #e7ebf1; background: #fff; }
.breadcrumb { display: flex; align-items: center; gap: 8px; color: #93a0b1; font-size: 12px; }
.breadcrumb strong { color: #2c3b50; font-weight: 600; }
.topbar-account { color: #748197; font-size: 12px; }
.service-state { display: flex; align-items: center; gap: 6px; margin-left: auto; padding: 6px; border: 0; background: transparent; color: var(--muted); font-size: 11px; cursor: pointer; }
.service-state span { width: 6px; height: 6px; border-radius: 50%; background: currentColor; }
.service-state.online span { background: var(--success); }
.service-state.offline { color: var(--danger); }
.menu-toggle { display: none; }
.page-content { min-width: 0; min-height: 0; overflow: auto; padding: 28px 30px 36px; }
.page-content > * { width: min(100%, 1240px); margin-inline: auto; }
.mobile-scrim { display: none; }

@media (max-width: 900px) {
  .workspace-shell { grid-template-columns: minmax(0, 1fr); }
  .sidebar { position: fixed; inset: 0 auto 0 0; width: min(290px, calc(100vw - 56px)); transform: translateX(-103%); transition: transform .2s ease; box-shadow: none; }
  .sidebar.sidebar-open { transform: translateX(0); box-shadow: 14px 0 40px rgb(26 42 64 / 14%); }
  .mobile-scrim { position: fixed; z-index: 9; inset: 0; display: block; background: rgb(24 35 54 / 27%); }
  .topbar { padding: 0 16px; }
  .menu-toggle { display: grid; margin-left: -7px; }
  .page-content { padding: 22px 18px 28px; }
}

@media (max-width: 560px) {
  .topbar-account { display: none; }
  .breadcrumb > span, .breadcrumb > svg { display: none; }
  .page-content { padding: 17px 12px 24px; }
}

@media (prefers-reduced-motion: reduce) {
  *, *::before, *::after { scroll-behavior: auto !important; transition-duration: .01ms !important; }
}
</style>

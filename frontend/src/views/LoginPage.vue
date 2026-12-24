<template>
  <main class="login-page">
    <section class="login-panel">
      <div class="brand-mark" aria-hidden="true"><span></span><span></span><span></span></div>
      <div class="login-heading">
        <h1>登录企业服务台</h1>
        <p v-if="!demo">请使用工号或管理员分配的账号登录。</p>
      </div>

      <form class="login-form" @submit.prevent="submitLogin">
        <label class="field">
          <span>账号</span>
          <input v-model.trim="username" autocomplete="username" placeholder="输入工号或账号" required />
        </label>
        <label class="field">
          <span>密码</span>
          <input v-model="password" type="password" autocomplete="current-password" placeholder="输入密码" required />
        </label>
        <p v-if="error" role="alert" class="login-error">{{ error }}</p>
        <button class="primary-btn login-submit" type="submit" :disabled="loading">
          {{ loading ? "正在登录…" : "登录" }}
          <ArrowRight v-if="!loading" :size="17" :stroke-width="1.8" aria-hidden="true" />
        </button>
      </form>

      <div v-if="demo" class="demo-access">
        <span>演示环境 · 选择体验账号</span>
        <div>
          <button type="button" @click="fillDemoUser('zhangsan')">张三</button>
          <button type="button" @click="fillDemoUser('hr_admin')">HR</button>
          <button type="button" @click="fillDemoUser('admin')">管理员</button>
        </div>
      </div>
    </section>

    <aside class="login-aside" aria-label="企业员工服务简介">
      <div class="aside-rule"></div>
      <h2>员工服务<br />与审批</h2>
      <p>查阅企业制度、申请请假与报销、跟进审批进度。需要人工协助时，可以把问题整理成工单交给服务台。</p>
    </aside>
  </main>
</template>

<script setup lang="ts">
import { onMounted, ref } from "vue";
import { useRoute, useRouter } from "vue-router";
import { ArrowRight } from "@lucide/vue";
import { checkHealth, extractErrorMessage, login } from "../services/enterpriseApi";
import { setCurrentUser } from "../services/session";

const route = useRoute();
const router = useRouter();
const demo = ref(false);
const username = ref("");
const password = ref("");
const loading = ref(false);
const error = ref("");

onMounted(async () => {
  try {
    const health = await checkHealth();
    demo.value = health.status === "UP" && health.demo === true;
  } catch {
    if (!loading.value) error.value = "暂时无法连接服务，请稍后重试。";
  }
});

function fillDemoUser(value: string): void {
  username.value = value;
  password.value = "123456";
  error.value = "";
}

async function submitLogin(): Promise<void> {
  if (loading.value) return;
  loading.value = true;
  error.value = "";
  try {
    const result = await login(username.value, password.value);
    setCurrentUser(result.user);
    const redirect = typeof route.query.redirect === "string" && /^\/(?!\/)/.test(route.query.redirect)
      ? route.query.redirect
      : "/";
    await router.replace(redirect);
  } catch (cause) {
    error.value = extractErrorMessage(cause);
  } finally {
    loading.value = false;
  }
}
</script>

<style scoped>
.login-page {
  display: grid;
  grid-template-columns: minmax(0, 1fr) minmax(320px, 0.82fr);
  width: min(1080px, calc(100% - 40px));
  min-height: min(700px, calc(100dvh - 40px));
  margin: 20px auto;
  overflow: hidden;
  background: var(--surface);
  border: 1px solid var(--line);
  border-radius: var(--radius-xl);
  box-shadow: var(--shadow-lg);
  animation: fade-rise var(--duration-slow) var(--ease-out);
}

.login-panel { display: flex; flex-direction: column; justify-content: center; width: min(100%, 480px); margin: 0 auto; padding: 56px 52px; }
.brand-mark { display: flex; width: 40px; height: 40px; align-items: flex-end; gap: 3px; padding: 9px; border-radius: 12px; background: var(--accent-soft); }
.brand-mark span { flex: 1; border-radius: 3px; background: var(--primary); }
.brand-mark span:nth-child(1) { height: 42%; opacity: .6; }
.brand-mark span:nth-child(2) { height: 70%; opacity: .8; }
.brand-mark span:nth-child(3) { height: 100%; }
.login-heading { margin: 46px 0 30px; }
.login-heading h1 { margin: 0 0 10px; font-size: 32px; font-weight: 680; letter-spacing: -.035em; }
.login-heading p { margin: 0; font-size: 13px; color: var(--muted); }
.login-form { display: grid; gap: 17px; }
.field { display: grid; gap: 7px; color: var(--ink-secondary); font-size: 13px; font-weight: 560; }
.field input { height: 44px; padding: 0 13px; border: 1px solid var(--line-strong); border-radius: 8px; color: var(--ink); background: var(--surface); }
.field input:focus { border-color: var(--primary); outline: 3px solid rgb(42 92 72 / 12%); }
.login-submit { display: flex; height: 46px; align-items: center; justify-content: center; gap: 9px; margin-top: 5px; }
.login-error { margin: 0; color: var(--danger); font-size: 13px; }
.demo-access { display: grid; gap: 12px; margin-top: 29px; padding-top: 22px; border-top: 1px solid var(--line); color: var(--muted); font-size: 12px; }
.demo-access > div { display: flex; flex-wrap: wrap; gap: 8px; }
.demo-access button { padding: 6px 11px; border: 1px solid var(--line-strong); border-radius: 20px; background: var(--surface); color: var(--ink-secondary); font-size: 12px; cursor: pointer; }
.demo-access button:hover { border-color: var(--accent); color: var(--primary); }
.login-aside {
  display: flex;
  flex-direction: column;
  justify-content: center;
  padding: 56px 52px;
  color: #fff;
  background:
    radial-gradient(120% 80% at 100% 0%, rgb(139 211 169 / 22%) 0%, transparent 55%),
  linear-gradient(165deg, #1c2922 0%, #2a5c48 55%, #1a3d32 100%);
}
.aside-rule { width: 48px; height: 3px; margin-bottom: 30px; background: var(--accent); border-radius: 2px; }
.login-aside h2 { margin: 0; font-size: clamp(34px, 4vw, 50px); font-weight: 560; line-height: 1.18; letter-spacing: -0.04em; }
.login-aside > p { max-width: 340px; margin: 22px 0 0; color: rgb(230 240 234 / 92%); font-size: 15px; line-height: 1.9; }

@media (max-width: 760px) {
  .login-page { grid-template-columns: minmax(0, 1fr); width: min(100% - 28px, 480px); min-height: auto; margin: 14px auto; }
  .login-panel { padding: 38px 28px 32px; }
  .login-heading { margin-top: 33px; }
  .login-aside { display: none; }
}
</style>

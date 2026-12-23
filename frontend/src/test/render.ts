import { render, type RenderOptions } from "@testing-library/vue";
import { computed, type Component } from "vue";
import { createMemoryHistory, createRouter, type RouteRecordRaw } from "vue-router";

const defaultRoutes: RouteRecordRaw[] = [
  { path: "/", name: "assistant", component: { template: "<div />" }, meta: { title: "AI 助手" } },
  { path: "/policy", name: "policy", component: { template: "<div />" }, meta: { title: "制度查询" } },
  { path: "/people", name: "people", component: { template: "<div />" }, meta: { title: "个人服务" } },
  { path: "/tickets", name: "tickets", component: { template: "<div />" }, meta: { title: "服务工单" } },
  { path: "/approvals", name: "approvals", component: { template: "<div />" }, meta: { title: "申请审批" } },
  { path: "/operations", name: "operations", component: { template: "<div />" }, meta: { title: "运营与审计" } },
  { path: "/users", name: "users", component: { template: "<div />" }, meta: { title: "账号管理" } },
  { path: "/knowledge", name: "knowledge", component: { template: "<div />" }, meta: { title: "知识库管理" } },
  { path: "/integrations", name: "integrations", component: { template: "<div />" }, meta: { title: "系统集成" } },
  { path: "/login", name: "login", component: { template: "<div />" } }
];

export async function renderWithRouter(
  component: Component,
  options: RenderOptions<Component> & { route?: string; demo?: boolean } = {}
) {
  const { route = "/", demo = true, global, ...rest } = options;
  const router = createRouter({
    history: createMemoryHistory(),
    routes: defaultRoutes
  });
  await router.push(route);
  await router.isReady();

  const result = render(component, {
    ...rest,
    global: {
      ...global,
      plugins: [...(global?.plugins || []), router],
      provide: {
        demo: computed(() => demo),
        ...(global?.provide || {})
      }
    }
  });

  return { ...result, router };
}

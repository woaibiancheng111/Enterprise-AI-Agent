import { createRouter, createWebHistory } from "vue-router";
import WorkspaceLayout from "../views/WorkspaceLayout.vue";
import LoginPage from "../views/LoginPage.vue";
import AgentWorkbench from "../views/AgentWorkbench.vue";
import EmployeeWorkspace from "../views/EmployeeWorkspace.vue";
import ApprovalWorkspace from "../views/ApprovalWorkspace.vue";
import OperationsAuditWorkspace from "../views/OperationsAuditWorkspace.vue";
import KnowledgeWorkspace from "../views/KnowledgeWorkspace.vue";
import IntegrationsWorkspace from "../views/IntegrationsWorkspace.vue";
import { currentUser, ensureCurrentUser, setCurrentUser } from "../services/session";
import { clearAuthToken } from "../services/enterpriseApi";

const router = createRouter({
  history: createWebHistory(),
  routes: [
    {
      path: "/login",
      name: "login",
      component: LoginPage
    },
    {
      path: "/",
      component: WorkspaceLayout,
      children: [
        { path: "", name: "assistant", component: AgentWorkbench, meta: { title: "AI 助手" } },
        { path: "policy", name: "policy", component: AgentWorkbench, props: { policy: true }, meta: { title: "制度查询" } },
        { path: "people", name: "people", component: EmployeeWorkspace, meta: { title: "个人服务" } },
        { path: "approvals", name: "approvals", component: ApprovalWorkspace, meta: { title: "申请审批", roles: ["HR", "ADMIN"] } },
        { path: "operations", name: "operations", component: OperationsAuditWorkspace, meta: { title: "运营与审计", roles: ["HR", "ADMIN"] } },
        { path: "knowledge", name: "knowledge", component: KnowledgeWorkspace, meta: { title: "知识库管理", roles: ["ADMIN"] } },
        { path: "integrations", name: "integrations", component: IntegrationsWorkspace, meta: { title: "系统集成", roles: ["ADMIN"] } }
      ]
    },
    { path: "/:pathMatch(.*)*", redirect: "/" }
  ]
});

router.beforeEach(async (to) => {
  try {
    await ensureCurrentUser();
  } catch {
    clearAuthToken();
    setCurrentUser(null);
  }

  if (to.name === "login") return currentUser.value ? { name: "assistant" } : true;
  if (!currentUser.value) {
    return { name: "login", query: { redirect: to.fullPath } };
  }

  const allowedRoles = to.meta.roles as string[] | undefined;
  if (allowedRoles && !allowedRoles.includes(currentUser.value.role)) {
    return { name: "assistant" };
  }

  return true;
});

export default router;

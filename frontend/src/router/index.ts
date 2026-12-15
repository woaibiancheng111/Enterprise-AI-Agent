import { createRouter, createWebHistory } from "vue-router";
import WorkspaceLayout from "../views/WorkspaceLayout.vue";
import LoginPage from "../views/LoginPage.vue";
import AgentWorkbench from "../views/AgentWorkbench.vue";
import EmployeeWorkspace from "../views/EmployeeWorkspace.vue";
import ApprovalWorkspace from "../views/ApprovalWorkspace.vue";
import OperationsAuditWorkspace from "../views/OperationsAuditWorkspace.vue";
import KnowledgeWorkspace from "../views/KnowledgeWorkspace.vue";
import IntegrationsWorkspace from "../views/IntegrationsWorkspace.vue";
import ServiceTicketWorkspace from "../views/ServiceTicketWorkspace.vue";
import UserManagementWorkspace from "../views/UserManagementWorkspace.vue";
import type { AccessPermission } from "../types/enterprise";
import { currentUser, ensureCurrentUser, setCurrentUser } from "../services/session";
import { clearAuthToken } from "../services/enterpriseApi";

declare module "vue-router" {
  interface RouteMeta {
    permission?: AccessPermission;
  }
}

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
        { path: "workspace", name: "business-workspace", component: EmployeeWorkspace },
        { path: "people", name: "people", component: EmployeeWorkspace, meta: { title: "个人服务", permission: "EMPLOYEE_SELF_SERVICE" } },
        { path: "tickets", name: "tickets", component: ServiceTicketWorkspace, meta: { title: "服务工单", permission: "EMPLOYEE_SELF_SERVICE" } },
        { path: "approvals", name: "approvals", component: ApprovalWorkspace, meta: { title: "申请审批", permission: "WORKFLOW_MANAGE" } },
        { path: "operations", name: "operations", component: OperationsAuditWorkspace, meta: { title: "运营与审计", permission: "AUDIT_READ" } },
        { path: "users", name: "users", component: UserManagementWorkspace, meta: { title: "账号管理", permission: "USER_MANAGE" } },
        { path: "knowledge", name: "knowledge", component: KnowledgeWorkspace, meta: { title: "知识库管理", permission: "KNOWLEDGE_MANAGE" } },
        { path: "integrations", name: "integrations", component: IntegrationsWorkspace, meta: { title: "系统集成", permission: "USER_MANAGE" } }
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

  const permissions = currentUser.value.permissions;
  if (to.name === "business-workspace") {
    return { name: permissions.includes("EMPLOYEE_SELF_SERVICE") ? "people" : "operations", query: to.query };
  }
  if (to.meta.permission && !permissions.includes(to.meta.permission)) {
    return { name: "assistant" };
  }

  return true;
});

export default router;

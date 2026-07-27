import { createRouter, createWebHistory } from "vue-router";
import AgentGatewayConsole from "../views/AgentGatewayConsole.vue";

const router = createRouter({
  history: createWebHistory(),
  routes: [
    {
      path: "/",
      name: "gateway-console",
      component: AgentGatewayConsole
    },
    {
      path: "/workspace",
      name: "business-workspace",
      component: () => import("../views/BusinessWorkspace.vue")
    }
  ]
});

export default router;

import { screen } from "@testing-library/vue";
import userEvent from "@testing-library/user-event";
import { beforeEach, describe, expect, it, vi } from "vitest";
import WorkspaceLayout from "./WorkspaceLayout.vue";
import { checkHealth, listGatewayPolicies, listSearchableDocuments } from "../services/enterpriseApi";
import { currentUser, setCurrentUser } from "../services/session";
import { getAuthToken, setAuthToken } from "../services/http";
import { adminUser, employeeUser, hrUser } from "../test/fixtures";
import { renderWithRouter } from "../test/render";

vi.mock("../services/enterpriseApi", async (importOriginal) => {
  const actual = await importOriginal<typeof import("../services/enterpriseApi")>();
  return {
    ...actual,
    checkHealth: vi.fn(),
    listGatewayPolicies: vi.fn(),
    listSearchableDocuments: vi.fn()
  };
});

describe("WorkspaceLayout", () => {
  beforeEach(() => {
    vi.mocked(checkHealth).mockResolvedValue({
      status: "UP",
      service: "enterprise-ai-agent",
      demo: true,
      searchMode: "bm25"
    });
    vi.mocked(listGatewayPolicies).mockResolvedValue([]);
    vi.mocked(listSearchableDocuments).mockResolvedValue([]);
  });

  it("shows employee self-service navigation and hides admin tools", async () => {
    setCurrentUser(employeeUser);
    await renderWithRouter(WorkspaceLayout);

    expect(screen.getByRole("navigation", { name: "工作区导航" })).toBeInTheDocument();
    expect(screen.getByRole("link", { name: "个人服务" })).toBeInTheDocument();
    expect(screen.getByRole("link", { name: "服务工单" })).toBeInTheDocument();
    expect(screen.queryByRole("link", { name: "账号管理" })).not.toBeInTheDocument();
    expect(screen.queryByRole("link", { name: "申请审批" })).not.toBeInTheDocument();
    expect(screen.getByText("员工")).toBeInTheDocument();
  });

  it("shows HR directory, approval and audit entries", async () => {
    setCurrentUser(hrUser);
    await renderWithRouter(WorkspaceLayout);

    expect(screen.getByRole("link", { name: "员工服务" })).toBeInTheDocument();
    expect(screen.getByRole("link", { name: "申请审批" })).toBeInTheDocument();
    expect(screen.getByRole("link", { name: "运营与审计" })).toBeInTheDocument();
    expect(screen.queryByRole("link", { name: "账号管理" })).not.toBeInTheDocument();
  });

  it("shows administrator tools and hides employee self-service", async () => {
    setCurrentUser(adminUser);
    await renderWithRouter(WorkspaceLayout);

    expect(screen.getByRole("link", { name: "账号管理" })).toBeInTheDocument();
    expect(screen.getByRole("link", { name: "知识库管理" })).toBeInTheDocument();
    expect(screen.getByRole("link", { name: "系统集成" })).toBeInTheDocument();
    expect(screen.getByRole("link", { name: "全局审计" })).toBeInTheDocument();
    expect(screen.queryByRole("link", { name: "个人服务" })).not.toBeInTheDocument();
    expect(screen.queryByRole("link", { name: "申请审批" })).not.toBeInTheDocument();
  });

  it("clears the session when the user logs out", async () => {
    const user = userEvent.setup();
    setAuthToken("jwt");
    setCurrentUser(employeeUser);
    const { router } = await renderWithRouter(WorkspaceLayout, {
      global: {
        stubs: {}
      }
    });

    await user.click(screen.getByRole("button", { name: "退出登录" }));

    expect(getAuthToken()).toBe("");
    expect(currentUser.value).toBeNull();
    expect(router.currentRoute.value.name).toBe("login");
  });
});

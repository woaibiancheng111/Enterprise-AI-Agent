import { render, screen } from "@testing-library/vue";
import userEvent from "@testing-library/user-event";
import { createMemoryHistory, createRouter } from "vue-router";
import { beforeEach, describe, expect, it, vi } from "vitest";
import LoginPage from "./LoginPage.vue";
import { checkHealth, login } from "../services/enterpriseApi";
import { currentUser, setCurrentUser } from "../services/session";
import { employeeUser } from "../test/fixtures";

vi.mock("../services/enterpriseApi", async (importOriginal) => {
  const actual = await importOriginal<typeof import("../services/enterpriseApi")>();
  return {
    ...actual,
    checkHealth: vi.fn(),
    login: vi.fn()
  };
});

async function renderLogin(redirect?: string) {
  const router = createRouter({
    history: createMemoryHistory(),
    routes: [
      { path: "/login", name: "login", component: LoginPage },
      { path: "/", name: "assistant", component: { template: "<p>工作台</p>" } },
      { path: "/people", name: "people", component: { template: "<p>个人服务页</p>" } }
    ]
  });
  await router.push(redirect ? { name: "login", query: { redirect } } : { name: "login" });
  await router.isReady();
  render({ template: "<RouterView />" }, { global: { plugins: [router] } });
  return router;
}

describe("LoginPage", () => {
  beforeEach(() => {
    setCurrentUser(null);
    vi.mocked(checkHealth).mockResolvedValue({
      status: "UP",
      service: "enterprise-ai-agent",
      demo: true,
      searchMode: "bm25"
    });
    vi.mocked(login).mockReset();
  });

  it("shows demo accounts and fills the selected credentials", async () => {
    const user = userEvent.setup();
    await renderLogin();

    expect(await screen.findByRole("button", { name: "张三" })).toBeInTheDocument();
    await user.click(screen.getByRole("button", { name: "张三" }));
    expect(screen.getByLabelText("账号")).toHaveValue("zhangsan");
    expect(screen.getByLabelText("密码")).toHaveValue("123456");
  });

  it("shows the API error and stays on the login page when credentials fail", async () => {
    const user = userEvent.setup();
    vi.mocked(login).mockRejectedValue(new Error("账号或密码错误"));
    const router = await renderLogin();

    await user.type(screen.getByLabelText("账号"), "zhangsan");
    await user.type(screen.getByLabelText("密码"), "wrong");
    await user.click(screen.getByRole("button", { name: "登录" }));

    expect(await screen.findByRole("alert")).toHaveTextContent("账号或密码错误");
    expect(router.currentRoute.value.name).toBe("login");
    expect(currentUser.value).toBeNull();
  });

  it("stores the session and follows a safe in-app redirect after login", async () => {
    const user = userEvent.setup();
    vi.mocked(login).mockResolvedValue({
      token: "jwt",
      expiresAt: 1,
      user: employeeUser
    });
    const router = await renderLogin("/people");

    await user.type(screen.getByLabelText("账号"), "zhangsan");
    await user.type(screen.getByLabelText("密码"), "123456");
    await user.click(screen.getByRole("button", { name: "登录" }));

    expect(await screen.findByText("个人服务页")).toBeInTheDocument();
    expect(currentUser.value?.displayName).toBe("张三");
    expect(router.currentRoute.value.path).toBe("/people");
  });

  it("ignores an open redirect after login", async () => {
    const user = userEvent.setup();
    vi.mocked(login).mockResolvedValue({
      token: "jwt",
      expiresAt: 1,
      user: employeeUser
    });
    const router = await renderLogin("//evil.example");

    await user.type(screen.getByLabelText("账号"), "zhangsan");
    await user.type(screen.getByLabelText("密码"), "123456");
    await user.click(screen.getByRole("button", { name: "登录" }));

    expect(await screen.findByText("工作台")).toBeInTheDocument();
    expect(router.currentRoute.value.path).toBe("/");
  });
});

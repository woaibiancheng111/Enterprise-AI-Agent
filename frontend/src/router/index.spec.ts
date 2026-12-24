import { beforeEach, describe, expect, it, vi } from "vitest";
import router from "./index";
import { getCurrentUser } from "../services/enterpriseApi";
import { clearAuthToken, setAuthToken } from "../services/http";
import { setCurrentUser } from "../services/session";
import { adminUser, employeeUser } from "../test/fixtures";

vi.mock("../services/enterpriseApi", async (importOriginal) => {
  const actual = await importOriginal<typeof import("../services/enterpriseApi")>();
  return {
    ...actual,
    getCurrentUser: vi.fn(),
    clearAuthToken: actual.clearAuthToken
  };
});

describe("route guards", () => {
  beforeEach(async () => {
    setCurrentUser(null);
    clearAuthToken();
    vi.mocked(getCurrentUser).mockReset();
    await router.replace("/login");
  });

  it("sends anonymous visitors to the login page", async () => {
    await router.push("/people");
    expect(router.currentRoute.value.name).toBe("login");
    expect(router.currentRoute.value.query.redirect).toBe("/people");
  });

  it("restores the session from a stored token", async () => {
    setAuthToken("jwt");
    vi.mocked(getCurrentUser).mockResolvedValue(employeeUser);

    await router.push("/");
    expect(getCurrentUser).toHaveBeenCalled();
    expect(router.currentRoute.value.name).toBe("assistant");
  });

  it("keeps employees out of administrator pages", async () => {
    setCurrentUser(employeeUser);
    await router.push("/users");
    expect(router.currentRoute.value.name).toBe("assistant");
  });

  it("allows administrators to open account management", async () => {
    setCurrentUser(adminUser);
    await router.push("/users");
    expect(router.currentRoute.value.name).toBe("users");
  });

  it("redirects a signed-in user away from the login page", async () => {
    setCurrentUser(employeeUser);
    await router.push("/");
    expect(router.currentRoute.value.name).toBe("assistant");
    await router.push("/login");
    expect(router.currentRoute.value.name).toBe("assistant");
  });
});

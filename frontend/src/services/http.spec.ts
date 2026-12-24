import { AxiosHeaders, type InternalAxiosRequestConfig } from "axios";
import { afterEach, describe, expect, it } from "vitest";
import { clearAuthToken, http, setAuthToken } from "./http";

const originalAdapter = http.defaults.adapter;

describe("http auth interceptor", () => {
  afterEach(() => {
    clearAuthToken();
    http.defaults.adapter = originalAdapter;
  });

  it("attaches a Bearer token when one is stored", async () => {
    setAuthToken("stored-token");
    let authorization: string | undefined;
    http.defaults.adapter = async (config: InternalAxiosRequestConfig) => {
      authorization = AxiosHeaders.from(config.headers).get("Authorization") as string | undefined;
      return {
        data: { ok: true },
        status: 200,
        statusText: "OK",
        headers: {},
        config
      };
    };

    await http.get("/auth/me");
    expect(authorization).toBe("Bearer stored-token");
  });

  it("omits Authorization when no token is stored", async () => {
    clearAuthToken();
    let authorization: unknown = "unset";
    http.defaults.adapter = async (config: InternalAxiosRequestConfig) => {
      authorization = AxiosHeaders.from(config.headers).get("Authorization");
      return {
        data: { ok: true },
        status: 200,
        statusText: "OK",
        headers: {},
        config
      };
    };

    await http.get("/enterprise/health");
    expect(authorization).toBeUndefined();
  });
});

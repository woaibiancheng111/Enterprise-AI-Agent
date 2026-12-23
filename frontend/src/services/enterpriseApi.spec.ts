import { AxiosError, type AxiosResponse, type InternalAxiosRequestConfig } from "axios";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { extractErrorMessage, login, streamPolicyAnswer } from "./enterpriseApi";
import { getAuthToken, http } from "./http";

function axiosError(partial: {
  status?: number;
  data?: unknown;
  code?: string;
  message?: string;
}): AxiosError {
  const error = new AxiosError(partial.message || "request failed", partial.code);
  if (partial.status) {
    error.response = {
      status: partial.status,
      data: partial.data,
      statusText: "Error",
      headers: {},
      config: {} as InternalAxiosRequestConfig
    } as AxiosResponse;
  }
  return error;
}

function sseStream(chunks: string[]): ReadableStream<Uint8Array> {
  const encoder = new TextEncoder();
  return new ReadableStream({
    start(controller) {
      for (const chunk of chunks) {
        controller.enqueue(encoder.encode(chunk));
      }
      controller.close();
    }
  });
}

describe("extractErrorMessage", () => {
  it("prefers the API message, then error, then HTTP status", () => {
    expect(extractErrorMessage(axiosError({ status: 403, data: { message: "没有权限执行该操作" } }))).toBe(
      "没有权限执行该操作"
    );
    expect(extractErrorMessage(axiosError({ status: 400, data: { error: "确认令牌无效" } }))).toBe("确认令牌无效");
    expect(extractErrorMessage(axiosError({ status: 502, data: {} }))).toBe("请求失败（HTTP 502）");
  });

  it("explains timeouts and generic failures", () => {
    expect(extractErrorMessage(axiosError({ code: "ECONNABORTED", message: "timeout of 60000ms exceeded" }))).toBe(
      "请求超时，请稍后重试。"
    );
    expect(extractErrorMessage(new Error("草稿生成失败"))).toBe("草稿生成失败");
    expect(extractErrorMessage("boom")).toBe("未知错误");
  });
});

describe("login", () => {
  beforeEach(() => {
    localStorage.clear();
  });

  afterEach(() => {
    vi.restoreAllMocks();
  });

  it("stores the returned token after a successful login", async () => {
    vi.spyOn(http, "post").mockResolvedValue({
      data: {
        token: "jwt-token",
        expiresAt: 1,
        user: {
          userId: "u1",
          username: "zhangsan",
          employeeId: "E001",
          displayName: "张三",
          role: "EMPLOYEE",
          permissions: ["EMPLOYEE_SELF_SERVICE"]
        }
      }
    });

    await login("zhangsan", "123456");
    expect(getAuthToken()).toBe("jwt-token");
  });
});

describe("streamPolicyAnswer", () => {
  afterEach(() => {
    vi.restoreAllMocks();
  });

  it("parses split SSE chunks, sources and a completion event", async () => {
    vi.spyOn(http, "post").mockResolvedValue({
      data: sseStream([
        "event:sources\ndata:[{\"sourceFile\":\"leave.md\",\"sourceType\":\"upload\",\"score\":1,\"highlight\":\"年假\"}]\n\nevent:chunk\ndata:请假",
        "需提前申请\n\nevent:done\ndata:[DONE]\n\n"
      ])
    });

    const chunks: string[] = [];
    const sources: unknown[] = [];
    await streamPolicyAnswer(
      "请假制度",
      (text) => chunks.push(text),
      (items) => sources.push(items),
      new AbortController().signal
    );

    expect(chunks).toEqual(["请假需提前申请"]);
    expect(sources).toEqual([
      [{ sourceFile: "leave.md", sourceType: "upload", score: 1, highlight: "年假" }]
    ]);
  });

  it("joins multiline SSE data and surfaces stream errors", async () => {
    vi.spyOn(http, "post").mockResolvedValue({
      data: sseStream(["event:chunk\ndata:第一条\ndata:第二条\n\nevent:error\ndata:制度问答未完成，请稍后重试。\n\n"])
    });

    const chunks: string[] = [];
    await expect(
      streamPolicyAnswer("报销", (text) => chunks.push(text), () => {}, new AbortController().signal)
    ).rejects.toThrow("制度问答未完成，请稍后重试。");
    expect(chunks).toEqual(["第一条\n第二条"]);
  });

  it("fails when the stream ends without a done event", async () => {
    vi.spyOn(http, "post").mockResolvedValue({
      data: sseStream(["event:chunk\ndata:半截回答\n\n"])
    });

    await expect(
      streamPolicyAnswer("考勤", () => {}, () => {}, new AbortController().signal)
    ).rejects.toThrow("制度查询中断，请重新提问。");
  });
});

import { fireEvent, screen, waitFor } from "@testing-library/vue";
import userEvent from "@testing-library/user-event";
import { AxiosError, type AxiosResponse, type InternalAxiosRequestConfig } from "axios";
import { KeepAlive } from "vue";
import { beforeEach, describe, expect, it, vi } from "vitest";
import AgentWorkbench from "./AgentWorkbench.vue";
import {
  cancelGatewayTool,
  confirmGatewayTool,
  listGatewayPolicies,
  listSearchableDocuments,
  requestGatewayTool,
  streamPolicyAnswer
} from "../services/enterpriseApi";
import { adminUser, employeeUser, gatewayResponse } from "../test/fixtures";
import { renderWithRouter } from "../test/render";

vi.mock("../services/enterpriseApi", async (importOriginal) => {
  const actual = await importOriginal<typeof import("../services/enterpriseApi")>();
  return {
    ...actual,
    requestGatewayTool: vi.fn(),
    confirmGatewayTool: vi.fn(),
    cancelGatewayTool: vi.fn(),
    streamPolicyAnswer: vi.fn(),
    listSearchableDocuments: vi.fn(),
    listGatewayPolicies: vi.fn()
  };
});

async function renderWorkbench(user = employeeUser, policy = false) {
  return renderWithRouter(
    {
      components: { AgentWorkbench, KeepAlive },
      props: {
        user: { type: Object, required: true },
        policy: { type: Boolean, default: false }
      },
      template: `<KeepAlive><AgentWorkbench :user="user" :policy="policy" /></KeepAlive>`
    },
    {
      props: { user, policy },
      route: policy ? "/policy" : "/"
    }
  );
}

describe("AgentWorkbench", () => {
  beforeEach(() => {
    vi.mocked(listSearchableDocuments).mockResolvedValue(["leave.md"]);
    vi.mocked(listGatewayPolicies).mockResolvedValue([]);
    vi.mocked(requestGatewayTool).mockReset();
    vi.mocked(confirmGatewayTool).mockReset();
    vi.mocked(cancelGatewayTool).mockReset();
    vi.mocked(streamPolicyAnswer).mockReset();
  });

  it("opens the two-step leave policy from the demo shortcut without starting an application", async () => {
    const user = userEvent.setup();
    vi.mocked(requestGatewayTool).mockResolvedValue(gatewayResponse({
      responseType: "KNOWLEDGE",
      executionStatus: "SUCCEEDED",
      decision: "ALLOW",
      riskLevel: "LOW",
      toolName: null,
      targetEmployeeId: null,
      targetEmployeeName: null,
      reason: "制度查询",
      confirmationRequired: false,
      confirmationToken: null,
      expiresAt: null,
      content: "任意天数均由直属主管初审，HR 考勤专员终审。"
    }));
    await renderWorkbench();

    await user.click(screen.getByRole("button", { name: /查找请假制度.*主管.*HR/ }));

    expect(requestGatewayTool).toHaveBeenCalledWith("请按公司制度说明请假审批流程", expect.any(String));
    expect(await screen.findByText(/任意天数均由直属主管初审/)).toBeInTheDocument();
    expect(screen.queryByRole("button", { name: "确认执行" })).not.toBeInTheDocument();
  });

  it("sends a question and shows the confirmation card for a write action", async () => {
    const user = userEvent.setup();
    vi.mocked(requestGatewayTool).mockResolvedValue(gatewayResponse());
    await renderWorkbench();

    await user.type(screen.getByLabelText("输入问题"), "我要请假两天");
    await user.click(screen.getByRole("button", { name: "发送" }));

    expect(await screen.findByText("我要请假两天")).toBeInTheDocument();
    expect(await screen.findByText("等待二次确认")).toBeInTheDocument();
    expect(requestGatewayTool).toHaveBeenCalledWith("我要请假两天", expect.any(String));
  });

  it("does not send a second request while the first one is still pending", async () => {
    const user = userEvent.setup();
    let resolveRequest: ((value: ReturnType<typeof gatewayResponse>) => void) | undefined;
    vi.mocked(requestGatewayTool).mockImplementation(
      () =>
        new Promise((resolve) => {
          resolveRequest = resolve;
        })
    );
    await renderWorkbench();

    await user.type(screen.getByLabelText("输入问题"), "查余额");
    await user.click(screen.getByRole("button", { name: "发送" }));
    expect(await screen.findByRole("status")).toHaveTextContent("正在处理你的问题…");
    expect(screen.getByRole("button", { name: "处理中…" })).toBeDisabled();

    await fireEvent.click(screen.getByRole("button", { name: "处理中…" }));
    expect(requestGatewayTool).toHaveBeenCalledTimes(1);

    resolveRequest?.(gatewayResponse({
      confirmationRequired: false,
      confirmationToken: null,
      executionStatus: "SUCCEEDED",
      decision: "ALLOW",
      content: "年假剩余 5 天。"
    }));
    expect(await screen.findByText("年假剩余 5 天。")).toBeInTheDocument();
  });

  it("confirms a pending action once and then shows the execution result", async () => {
    const user = userEvent.setup();
    vi.mocked(requestGatewayTool).mockResolvedValue(gatewayResponse());
    let resolveConfirm: ((value: ReturnType<typeof gatewayResponse>) => void) | undefined;
    vi.mocked(confirmGatewayTool).mockImplementation(
      () =>
        new Promise((resolve) => {
          resolveConfirm = resolve;
        })
    );
    await renderWorkbench();

    await user.type(screen.getByLabelText("输入问题"), "我要请假两天");
    await user.click(screen.getByRole("button", { name: "发送" }));
    const confirm = await screen.findByRole("button", { name: "确认执行" });
    await fireEvent.click(confirm);
    await fireEvent.click(confirm);

    expect(confirmGatewayTool).toHaveBeenCalledTimes(1);
    expect(confirmGatewayTool).toHaveBeenCalledWith("token-1", expect.any(String));
    expect(screen.getByRole("button", { name: "确认执行" })).toBeDisabled();

    resolveConfirm?.(gatewayResponse({
      confirmationRequired: false,
      confirmationToken: null,
      executionStatus: "SUCCEEDED",
      decision: "ALLOW",
      content: "请假申请已提交。"
    }));

    expect(await screen.findByText("执行成功")).toBeInTheDocument();
    expect(screen.getByText("请假申请已提交。")).toBeInTheDocument();
    expect(screen.queryByRole("button", { name: "确认执行" })).not.toBeInTheDocument();
  });

  it("cancels a pending action and shows the cancelled state", async () => {
    const user = userEvent.setup();
    vi.mocked(requestGatewayTool).mockResolvedValue(gatewayResponse());
    vi.mocked(cancelGatewayTool).mockResolvedValue(gatewayResponse({
      confirmationRequired: false,
      confirmationToken: null,
      executionStatus: "CANCELLED",
      content: "已取消本次请假申请。"
    }));
    await renderWorkbench();

    await user.type(screen.getByLabelText("输入问题"), "我要请假两天");
    await user.click(screen.getByRole("button", { name: "发送" }));
    await user.click(await screen.findByRole("button", { name: "取消操作" }));

    expect(cancelGatewayTool).toHaveBeenCalledWith("token-1", expect.any(String));
    expect(await screen.findByText("操作已取消")).toBeInTheDocument();
    expect(screen.getByText("已取消本次请假申请。")).toBeInTheDocument();
  });

  it("expires the confirmation after a 400 response and keeps retry available after other errors", async () => {
    const user = userEvent.setup();
    vi.mocked(requestGatewayTool).mockResolvedValue(gatewayResponse());
    const expired = new AxiosError("Request failed");
    expired.response = {
      status: 400,
      data: { message: "确认令牌已失效" },
      statusText: "Bad Request",
      headers: {},
      config: {} as InternalAxiosRequestConfig
    } as AxiosResponse;
    vi.mocked(confirmGatewayTool).mockRejectedValueOnce(expired);
    await renderWorkbench();

    await user.type(screen.getByLabelText("输入问题"), "我要请假两天");
    await user.click(screen.getByRole("button", { name: "发送" }));
    await user.click(await screen.findByRole("button", { name: "确认执行" }));

    expect(await screen.findByRole("alert")).toHaveTextContent("确认令牌已失效");
    expect(screen.getByText("确认已失效")).toBeInTheDocument();
    expect(screen.queryByRole("button", { name: "确认执行" })).not.toBeInTheDocument();
  });

  it("keeps the confirmation card when confirm fails with a retryable error", async () => {
    const user = userEvent.setup();
    vi.mocked(requestGatewayTool).mockResolvedValue(gatewayResponse());
    vi.mocked(confirmGatewayTool).mockRejectedValue(new Error("网关暂时不可用"));
    await renderWorkbench();

    await user.type(screen.getByLabelText("输入问题"), "我要请假两天");
    await user.click(screen.getByRole("button", { name: "发送" }));
    await user.click(await screen.findByRole("button", { name: "确认执行" }));

    expect(await screen.findByRole("alert")).toHaveTextContent("网关暂时不可用");
    expect(screen.getByRole("button", { name: "确认执行" })).toBeEnabled();
  });

  it("shows a request error when the assistant call fails", async () => {
    const user = userEvent.setup();
    vi.mocked(requestGatewayTool).mockRejectedValue(new Error("无法连接助手"));
    await renderWorkbench();

    await user.type(screen.getByLabelText("输入问题"), "查余额");
    await user.click(screen.getByRole("button", { name: "发送" }));

    expect(await screen.findByRole("alert")).toHaveTextContent("无法连接助手");
  });

  it("streams a policy answer and reports an empty completion", async () => {
    const user = userEvent.setup();
    vi.mocked(streamPolicyAnswer).mockImplementation(async (_message, onChunk, onSources) => {
      onSources([
        {
          sourceFile: "leave.md",
          sourceType: "upload",
          score: 1,
          highlight: "年假"
        }
      ]);
      onChunk("年假按工龄计算。");
    });
    await renderWorkbench(employeeUser, true);

    await user.type(screen.getByLabelText("输入问题"), "年假怎么算");
    await user.click(screen.getByRole("button", { name: "发送" }));

    expect(await screen.findByText("年假按工龄计算。")).toBeInTheDocument();
    expect(screen.getByText("查看 1 条参考来源")).toBeInTheDocument();

    vi.mocked(streamPolicyAnswer).mockResolvedValue(undefined);
    await user.click(screen.getByRole("button", { name: "新对话" }));
    await user.type(screen.getByLabelText("输入问题"), "再说一次");
    await user.click(screen.getByRole("button", { name: "发送" }));
    expect(await screen.findByRole("alert")).toHaveTextContent("暂时无法生成答复，请稍后再试。");
  });

  it("hides employee service actions for an administrator", async () => {
    await renderWorkbench(adminUser);

    expect(screen.getByRole("heading", { name: "AI 助手" })).toBeInTheDocument();
    expect(screen.queryByRole("link", { name: /申请请假/ })).not.toBeInTheDocument();
    expect(screen.getByPlaceholderText("输入想了解的制度问题…")).toBeInTheDocument();
    await waitFor(() => {
      expect(listSearchableDocuments).toHaveBeenCalled();
    });
  });
});

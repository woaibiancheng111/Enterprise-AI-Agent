import { fireEvent, render, screen } from "@testing-library/vue";
import { beforeEach, describe, expect, it, vi } from "vitest";
import ServiceTicketCard from "./ServiceTicketCard.vue";
import { submitServiceTicket } from "../services/enterpriseApi";
import type { ServiceTicketDraft } from "../types/enterprise";

vi.mock("../services/enterpriseApi", async (importOriginal) => {
  const actual = await importOriginal<typeof import("../services/enterpriseApi")>();
  return {
    ...actual,
    submitServiceTicket: vi.fn()
  };
});

const readyDraft: ServiceTicketDraft = {
  ticketId: "T-1",
  employeeName: "张三",
  employeeId: "E001",
  department: "研发",
  requirementType: "办公设备",
  title: "更换键盘",
  description: "键盘失灵",
  priority: "中",
  status: "READY_TO_SUBMIT",
  assigneeGroup: "IT 服务台",
  sla: "1 个工作日",
  requiredFields: [],
  missingFields: [],
  actionItems: [],
  createdAt: "2026-12-23T08:00:00Z"
};

describe("ServiceTicketCard", () => {
  beforeEach(() => {
    vi.mocked(submitServiceTicket).mockReset();
  });

  it("submits a ready ticket once even if the user double-clicks", async () => {
    let resolveSubmit: ((value: Awaited<ReturnType<typeof submitServiceTicket>>) => void) | undefined;
    vi.mocked(submitServiceTicket).mockImplementation(
      () =>
        new Promise((resolve) => {
          resolveSubmit = resolve;
        })
    );

    render(ServiceTicketCard, { props: { draft: readyDraft } });
    const submit = screen.getByRole("button", { name: "提交服务请求" });
    await fireEvent.click(submit);
    await fireEvent.click(submit);

    expect(submitServiceTicket).toHaveBeenCalledTimes(1);
    resolveSubmit?.({
      success: true,
      message: "工单已提交",
      ticket: { ...readyDraft, status: "SUBMITTED" },
      submittedAt: "2026-12-23T08:01:00Z"
    });

    expect(await screen.findByText("工单已提交")).toBeInTheDocument();
    expect(screen.getByText("已提交")).toBeInTheDocument();
  });

  it("keeps the draft and shows the API error when submit fails", async () => {
    vi.mocked(submitServiceTicket).mockRejectedValue(new Error("服务台暂时不可用"));
    render(ServiceTicketCard, { props: { draft: readyDraft } });

    await fireEvent.click(screen.getByRole("button", { name: "提交服务请求" }));

    expect(await screen.findByRole("status")).toHaveTextContent("服务台暂时不可用");
    expect(screen.getByRole("button", { name: "提交服务请求" })).toBeEnabled();
  });
});

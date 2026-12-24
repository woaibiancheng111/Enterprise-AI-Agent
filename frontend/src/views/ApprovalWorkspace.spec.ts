import { screen } from "@testing-library/vue";
import userEvent from "@testing-library/user-event";
import { beforeEach, describe, expect, it, vi } from "vitest";
import ApprovalWorkspace from "./ApprovalWorkspace.vue";
import { listWorkflowApplications, reviewLeaveApplication } from "../services/enterpriseApi";
import { employeeUser, managerUser, pendingLeaveApplication } from "../test/fixtures";
import { renderWithRouter } from "../test/render";

vi.mock("../services/enterpriseApi", async (importOriginal) => {
  const actual = await importOriginal<typeof import("../services/enterpriseApi")>();
  return {
    ...actual,
    listWorkflowApplications: vi.fn(),
    reviewLeaveApplication: vi.fn()
  };
});

describe("ApprovalWorkspace", () => {
  beforeEach(() => {
    vi.mocked(listWorkflowApplications).mockResolvedValue({
      success: true,
      count: 1,
      applications: [pendingLeaveApplication()]
    });
    vi.mocked(reviewLeaveApplication).mockReset();
  });

  it("does not load or show the review inbox without workflow permission", async () => {
    await renderWithRouter(ApprovalWorkspace, { props: { user: employeeUser } });

    expect(screen.queryByRole("heading", { name: "申请审批" })).not.toBeInTheDocument();
    expect(listWorkflowApplications).not.toHaveBeenCalled();
  });

  it("lets a manager approve a pending leave request", async () => {
    const user = userEvent.setup();
    vi.mocked(reviewLeaveApplication).mockResolvedValue({
      success: true,
      message: "已通过该请假申请",
      application: { ...pendingLeaveApplication(), status: "APPROVED" }
    });
    await renderWithRouter(ApprovalWorkspace, { props: { user: managerUser } });

    expect(await screen.findByText("回家办事")).toBeInTheDocument();
    await user.click(screen.getByRole("button", { name: "通过" }));
    expect(await screen.findByRole("heading", { name: "通过申请" })).toBeInTheDocument();
    await user.click(screen.getByRole("button", { name: "确认通过" }));

    expect(reviewLeaveApplication).toHaveBeenCalledWith("LV-100", {
      decision: "APPROVED",
      comment: "审批通过"
    });
    expect(await screen.findByRole("status")).toHaveTextContent("已通过该请假申请");
  });

  it("shows a load error from the API", async () => {
    vi.mocked(listWorkflowApplications).mockRejectedValue(new Error("审批服务不可用"));
    await renderWithRouter(ApprovalWorkspace, { props: { user: managerUser } });

    expect(await screen.findByRole("alert")).toHaveTextContent("加载审批列表失败，审批服务不可用");
  });
});

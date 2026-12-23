import { fireEvent, render, screen } from "@testing-library/vue";
import userEvent from "@testing-library/user-event";
import { describe, expect, it, vi } from "vitest";
import ApplicationForm from "./ApplicationForm.vue";
import { submitLeaveApplication } from "../services/enterpriseApi";

vi.mock("../services/enterpriseApi", async (importOriginal) => {
  const actual = await importOriginal<typeof import("../services/enterpriseApi")>();
  return {
    ...actual,
    submitLeaveApplication: vi.fn()
  };
});

const employee = {
  employeeId: "E001",
  name: "张三",
  department: "研发",
  position: "工程师",
  email: "zhangsan@example.com",
  phone: "13800000000",
  joinDate: "2020-01-01"
};

describe("ApplicationForm", () => {
  it("rejects a leave request whose end date is before the start date", async () => {
    const user = userEvent.setup();
    render(ApplicationForm, { props: { employee, type: "leave" } });

    await fireEvent.update(screen.getByLabelText("开始日期"), "2026-12-25");
    await fireEvent.update(screen.getByLabelText("结束日期"), "2026-12-24");
    await user.type(screen.getByLabelText("请假原因"), "回家");
    await fireEvent.submit(screen.getByRole("button", { name: "提交申请" }).closest("form")!);

    expect(await screen.findByRole("alert")).toHaveTextContent("结束日期不能早于开始日期。");
    expect(submitLeaveApplication).not.toHaveBeenCalled();
  });
});

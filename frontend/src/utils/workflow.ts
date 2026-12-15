import type {
  SubmitLeaveRequest,
  SubmitReimbursementRequest,
  WorkflowApplication,
  WorkflowApplicationStatus
} from "../types/enterprise";

export const leaveTypes: Record<SubmitLeaveRequest["leaveType"], string> = {
  ANNUAL: "年假",
  SICK: "病假",
  PERSONAL: "事假",
  MARRIAGE: "婚假",
  MATERNITY: "产假"
};

export const reimbursementTypes: Record<SubmitReimbursementRequest["type"], string> = {
  TRAVEL: "差旅费",
  MEAL: "餐费",
  TRANSPORT: "交通费",
  OFFICE: "办公用品",
  OTHER: "其他"
};

export const applicationStatuses: Record<WorkflowApplicationStatus, string> = {
  PENDING: "待审批",
  APPROVED: "已通过",
  REJECTED: "已驳回"
};

const applicationTypes: Record<string, string> = { ...leaveTypes, ...reimbursementTypes };

export function applicationSummary(application: WorkflowApplication): string {
  const label = applicationTypes[application.applicationType] || application.applicationType;
  if (application.type === "leave") {
    return `${label} · ${application.startDate} 至 ${application.endDate} · ${application.days} 天`;
  }
  return `${label}报销 · ${Number(application.amount).toFixed(2)} 元`;
}

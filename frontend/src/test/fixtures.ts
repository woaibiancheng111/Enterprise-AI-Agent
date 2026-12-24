import type { GatewayToolResponse, UserProfile, WorkflowApplication } from "../types/enterprise";

export const employeeUser: UserProfile = {
  userId: "u-zhangsan",
  username: "zhangsan",
  employeeId: "E001",
  displayName: "张三",
  role: "EMPLOYEE",
  permissions: ["EMPLOYEE_SELF_SERVICE"]
};

export const managerUser: UserProfile = {
  userId: "u-manager",
  username: "demo_manager",
  employeeId: "E010",
  displayName: "主管",
  role: "MANAGER",
  permissions: ["EMPLOYEE_SELF_SERVICE", "WORKFLOW_MANAGE"]
};

export const hrUser: UserProfile = {
  userId: "u-hr",
  username: "hr_admin",
  employeeId: "E100",
  displayName: "HR",
  role: "HR",
  permissions: ["EMPLOYEE_SELF_SERVICE", "EMPLOYEE_DIRECTORY_READ", "WORKFLOW_MANAGE", "AUDIT_READ"]
};

export const adminUser: UserProfile = {
  userId: "u-admin",
  username: "admin",
  employeeId: null,
  displayName: "管理员",
  role: "ADMIN",
  permissions: ["AUDIT_READ", "KNOWLEDGE_MANAGE", "USER_MANAGE"]
};

export function gatewayResponse(overrides: Partial<GatewayToolResponse> = {}): GatewayToolResponse {
  return {
    success: true,
    responseType: "BUSINESS_TOOL",
    traceId: "trace-1",
    decision: "NEED_CONFIRMATION",
    riskLevel: "HIGH",
    executionStatus: "PENDING_CONFIRMATION",
    toolName: "submitLeave",
    targetEmployeeId: "E001",
    targetEmployeeName: "张三",
    reason: "写操作需要确认",
    confirmationRequired: true,
    confirmationToken: "token-1",
    expiresAt: "2026-12-23T12:00:00Z",
    content: "将提交 2 天年假申请。",
    citations: [],
    rewrittenQuery: null,
    searchStrategy: null,
    retrievalTimeMs: null,
    ...overrides
  };
}

export function pendingLeaveApplication(): WorkflowApplication {
  return {
    approval: {
      canReview: true,
      steps: [
        {
          ordinal: 1,
          version: "v1",
          role: "MANAGER",
          decision: null,
          reviewerId: null,
          reviewedAt: null,
          comment: null
        }
      ]
    },
    type: "leave",
    applicationId: "LV-100",
    employeeId: "E001",
    employeeName: "张三",
    department: "研发",
    applicationType: "ANNUAL",
    startDate: "2026-12-24",
    endDate: "2026-12-25",
    days: 2,
    amount: null,
    description: "回家办事",
    invoiceNumber: null,
    status: "PENDING",
    applyDate: "2026-12-23",
    reviewerId: null,
    reviewComment: null,
    reviewedAt: null
  };
}

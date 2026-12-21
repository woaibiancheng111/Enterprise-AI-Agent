// ==================== 身份与权限 ====================

export interface UserProfile {
  userId: string;
  username: string;
  employeeId: string | null;
  displayName: string;
  role: "EMPLOYEE" | "HR" | "ADMIN" | string;
  permissions: AccessPermission[];
}

export type AccessPermission =
  | "EMPLOYEE_SELF_SERVICE"
  | "EMPLOYEE_DIRECTORY_READ"
  | "WORKFLOW_MANAGE"
  | "AUDIT_READ"
  | "KNOWLEDGE_MANAGE"
  | "USER_MANAGE";

export type UserRole = "MANAGER" | "DIRECTOR" | "FINANCE" | "HR_LEAD" | "EMPLOYEE" | "HR" | "ADMIN";

export interface LoginResponse {
  token: string;
  expiresAt: number;
  user: UserProfile;
}

// ==================== Agent 网关 ====================

export interface GatewayToolResponse {
  success: boolean;
  responseType: "KNOWLEDGE" | "BUSINESS_TOOL" | string;
  traceId: string;
  decision: "ALLOW" | "DENY" | "NEED_CONFIRMATION" | string;
  riskLevel: "LOW" | "MEDIUM" | "HIGH" | string;
  executionStatus: "NOT_EXECUTED" | "PENDING_CONFIRMATION" | "CANCELLED" | "SUCCEEDED" | "FAILED" | string;
  toolName: string | null;
  targetEmployeeId: string | null;
  targetEmployeeName: string | null;
  reason: string;
  confirmationRequired: boolean;
  confirmationToken: string | null;
  expiresAt: string | null;
  content: string;
  citations: GatewayCitation[];
  rewrittenQuery: string | null;
  searchStrategy: string | null;
  retrievalTimeMs: number | null;
}

export interface GatewayCitation {
  sourceFile: string;
  sourceType: string;
  score: number;
  highlight: string;
  chunkIndex?: number;
  content?: string;
  citation?: string;
}

export interface GatewayPolicyCard {
  code: string;
  name: string;
  tools: string;
  riskLevel: "LOW" | "MEDIUM" | "HIGH" | string;
  rule: string;
  decisionFlow: string;
  confirmationRequired: boolean;
}

export interface GatewayAuditLog {
  id: number;
  traceId: string | null;
  eventType:
    | "POLICY_DECISION"
    | "TOOL_EXECUTION"
    | "TOOL_INVOCATION"
    | "TOOL_LAYER_DENY"
    | "KNOWLEDGE_RESPONSE"
    | "CONFIRMATION_REJECTED"
    | "CONFIRMATION_CANCELLED"
    | string
    | null;
  gatewayDecision: "ALLOW" | "DENY" | "NEED_CONFIRMATION" | string | null;
  riskLevel: "LOW" | "MEDIUM" | "HIGH" | string | null;
  executionStatus: "NOT_EXECUTED" | "PENDING_CONFIRMATION" | "CANCELLED" | "SUCCEEDED" | "FAILED" | string | null;
  reason: string | null;
  toolName: string;
  domain: string;
  actorId: string;
  targetEmployeeId: string | null;
  targetEmployeeName: string | null;
  inputJson: string | null;
  resultSummary: string | null;
  success: boolean;
  createdAt: string;
}

export interface GatewayAuditListResponse {
  success: boolean;
  count: number;
  logs: GatewayAuditLog[];
}

// ==================== 账号管理 ====================

export interface UserAccount {
  userId: string;
  username: string;
  employeeId: string | null;
  displayName: string;
  role: UserRole;
  enabled: boolean;
  createdAt: string;
}

export interface UserAccountListResponse {
  success: boolean;
  count: number;
  users: UserAccount[];
}

// ==================== 审批流程 ====================

export type WorkflowApplicationType = "leave" | "reimbursement";
export type WorkflowApplicationStatus = "PENDING" | "APPROVED" | "REJECTED";

export interface WorkflowApplication {
  approval: {
    canReview: boolean;
    steps: Array<{
      ordinal: number;
      version: string;
      role: string;
      decision: "APPROVED" | "REJECTED" | null;
      reviewerId: string | null;
      reviewedAt: string | null;
      comment: string | null;
    }>;
  };
  type: WorkflowApplicationType;
  applicationId: string;
  employeeId: string;
  employeeName: string;
  department: string;
  applicationType: string;
  startDate: string | null;
  endDate: string | null;
  days: number | null;
  amount: number | null;
  description: string;
  invoiceNumber: string | null;
  status: WorkflowApplicationStatus | string;
  applyDate: string;
  reviewerId: string | null;
  reviewComment: string | null;
  reviewedAt: string | null;
}

export interface WorkflowApplicationListResponse {
  success: boolean;
  count: number;
  applications: WorkflowApplication[];
}

export interface ReviewRequest {
  decision: "APPROVED" | "REJECTED";
  comment: string;
}

export interface ReviewResponse {
  success: boolean;
  message: string;
  application: WorkflowApplication;
}

export interface SubmitLeaveRequest {
  employeeId: string;
  leaveType: "ANNUAL" | "SICK" | "PERSONAL" | "MARRIAGE" | "MATERNITY";
  startDate: string;
  endDate: string;
  reason: string;
}

export type ReimbursementType = "TRAVEL" | "MEAL" | "TRANSPORT" | "OFFICE" | "OTHER";

export interface SubmitReimbursementRequest {
  employeeId: string;
  type: ReimbursementType;
  amount: number;
  description: string;
  invoiceNumber?: string;
}

export interface SubmitApplicationResponse {
  success: boolean;
  message: string;
  application: WorkflowApplication | null;
}

// ==================== 员工视图 ====================

export interface EmployeeCard {
  employeeId: string;
  name: string;
  department: string;
  position: string;
  email: string;
  phone: string;
  joinDate: string;
}

export interface LeaveBalance {
  employeeId: string;
  annualLeave: number;
  sickLeave: number;
  marriageLeave: number;
  maternityLeave: number;
}

export interface EmployeeListResponse {
  success: boolean;
  count: number;
  employees: EmployeeCard[];
}

export interface EmployeeOverviewResponse {
  success: boolean;
  employee: EmployeeCard | null;
  leaveBalance: LeaveBalance | null;
  applications: WorkflowApplication[];
  summary: {
    pending: number;
    approved: number;
    rejected: number;
    total: number;
  };
}

// ==================== 服务工单 ====================

/** 与后端 ServiceTicketDraft 一一对应的工单草稿。 */
export interface ServiceTicketDraft {
  ticketId: string;
  employeeName: string;
  employeeId: string | null;
  department: string;
  requirementType: string;
  title: string;
  description: string;
  priority: string;
  status: "NEED_MORE_INFO" | "READY_TO_SUBMIT" | "SUBMITTED" | string;
  assigneeGroup: string;
  sla: string;
  requiredFields: string[];
  missingFields: string[];
  actionItems: string[];
  createdAt: string;
}

export interface SubmitTicketResponse {
  success: boolean;
  message: string;
  ticket: ServiceTicketDraft;
  submittedAt: string;
}

// ==================== 运营指标与 MCP ====================

export interface OperationsMetricsResponse {
  from: string;
  to: string;
  generatedAt: string;
  toolCalls: OperationsSummary;
  tickets: OperationsSummary;
  approvals: OperationsSummary;
  topTools: ToolUsage[];
}

export interface OperationsSummary {
  total: number;
  successful: number;
  failed: number;
  byStatus: Record<string, number>;
}

export interface ToolUsage {
  toolName: string;
  total: number;
  successful: number;
  failed: number;
  successRate: number;
}

export interface McpStatus {
  enabled: boolean;
  serverName: string;
  serverType: string;
  sseEndpoint: string;
  messageEndpoint: string;
  toolCount: number;
  domains: string[];
  checkedAt: string;
}

export interface McpToolCard {
  name: string;
  domain: string;
  description: string;
  inputSchema: string;
}

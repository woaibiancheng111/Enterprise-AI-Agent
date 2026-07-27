import type {
  EmployeeListResponse,
  EmployeeOverviewResponse,
  GatewayAuditListResponse,
  GatewayAuditLog,
  GatewayPolicyCard,
  GatewayToolResponse,
  LoginResponse,
  ReviewRequest,
  ReviewResponse,
  ServiceTicketDraft,
  SubmitLeaveRequest,
  SubmitLeaveResponse,
  SubmitTicketResponse,
  UserAccount,
  UserAccountListResponse,
  UserProfile,
  UserRole,
  WorkflowApplicationListResponse
} from "../types/enterprise";
import { http, setAuthToken } from "./http";

export { getAuthToken, setAuthToken, clearAuthToken } from "./http";

// ==================== 认证与账号 ====================

export async function login(username: string, password: string): Promise<LoginResponse> {
  const { data } = await http.post<LoginResponse>("/auth/login", { username, password });
  setAuthToken(data.token);
  return data;
}

export async function getCurrentUser(): Promise<UserProfile> {
  const { data } = await http.get<UserProfile>("/auth/me");
  return data;
}

export async function listUserAccounts(): Promise<UserAccount[]> {
  const { data } = await http.get<UserAccountListResponse>("/admin/users");
  return data.users;
}

export async function updateUserAccess(
  userId: string,
  access: { role?: UserRole; enabled?: boolean }
): Promise<UserAccount> {
  const { data } = await http.patch<UserAccount>(
    `/admin/users/${encodeURIComponent(userId)}/access`,
    access
  );
  return data;
}

export async function checkHealth(): Promise<{ status: string; service: string }> {
  const { data } = await http.get<{ status: string; service: string }>("/enterprise/health");
  return data;
}

// ==================== Agent 网关 ====================

export async function requestGatewayTool(message: string, chatId: string): Promise<GatewayToolResponse> {
  const { data } = await http.post<GatewayToolResponse>("/gateway/tool-chat", { message, chatId });
  return data;
}

export async function confirmGatewayTool(confirmationToken: string, chatId: string): Promise<GatewayToolResponse> {
  const { data } = await http.post<GatewayToolResponse>("/gateway/tool-chat/confirm", { confirmationToken, chatId });
  return data;
}

export async function cancelGatewayTool(confirmationToken: string, chatId: string): Promise<GatewayToolResponse> {
  const { data } = await http.post<GatewayToolResponse>("/gateway/tool-chat/cancel", { confirmationToken, chatId });
  return data;
}

export async function listGatewayPolicies(): Promise<GatewayPolicyCard[]> {
  const { data } = await http.get<GatewayPolicyCard[]>("/gateway/policies");
  return data;
}

export async function listGatewayAuditLogs(limit: number = 20): Promise<GatewayAuditLog[]> {
  const { data } = await http.get<GatewayAuditListResponse>("/audit/tool-calls", {
    params: { domain: "agent-gateway", limit }
  });
  return data.logs;
}

// ==================== 知识库管理 ====================

export interface DocumentListResponse {
  success: boolean;
  documents: string[];
  count: number;
}

export interface UploadResponse {
  success: boolean;
  message: string;
  filename?: string;
  chunks?: number;
}

export async function listDocuments(): Promise<DocumentListResponse> {
  const { data } = await http.get<DocumentListResponse>("/knowledge/list");
  return data;
}

export async function uploadDocument(file: File): Promise<UploadResponse> {
  const formData = new FormData();
  formData.append("file", file);
  const { data } = await http.post<UploadResponse>("/knowledge/upload", formData, {
    headers: { "Content-Type": "multipart/form-data" }
  });
  return data;
}

export async function deleteDocument(filename: string): Promise<{ success: boolean; message: string }> {
  const { data } = await http.delete<{ success: boolean; message: string }>(
    `/knowledge/file/${encodeURIComponent(filename)}`
  );
  return data;
}

// ==================== 审批流程 ====================

export async function listWorkflowApplications(
  type: "all" | "leave" | "reimbursement",
  status: "all" | "PENDING" | "APPROVED" | "REJECTED"
): Promise<WorkflowApplicationListResponse> {
  const { data } = await http.get<WorkflowApplicationListResponse>("/workflow/applications", {
    params: { type, status }
  });
  return data;
}

export async function submitLeaveApplication(request: SubmitLeaveRequest): Promise<SubmitLeaveResponse> {
  const { data } = await http.post<SubmitLeaveResponse>("/workflow/leave", request);
  return data;
}

export async function reviewLeaveApplication(
  applicationId: string,
  request: ReviewRequest
): Promise<ReviewResponse> {
  const { data } = await http.post<ReviewResponse>(
    `/workflow/leave/${encodeURIComponent(applicationId)}/review`,
    request
  );
  return data;
}

export async function reviewReimbursementApplication(
  applicationId: string,
  request: ReviewRequest
): Promise<ReviewResponse> {
  const { data } = await http.post<ReviewResponse>(
    `/workflow/reimbursement/${encodeURIComponent(applicationId)}/review`,
    request
  );
  return data;
}

// ==================== 员工视图 ====================

export async function listEmployees(
  keyword: string = "",
  department: string = "all"
): Promise<EmployeeListResponse> {
  const { data } = await http.get<EmployeeListResponse>("/employees", {
    params: { keyword, department }
  });
  return data;
}

export async function getMyEmployeeOverview(): Promise<EmployeeOverviewResponse> {
  const { data } = await http.get<EmployeeOverviewResponse>("/employees/me/overview");
  return data;
}

export async function getEmployeeOverview(employeeId: string): Promise<EmployeeOverviewResponse> {
  const { data } = await http.get<EmployeeOverviewResponse>(`/employees/${encodeURIComponent(employeeId)}/overview`);
  return data;
}

// ==================== 服务工单 ====================

export async function draftServiceTicket(message: string): Promise<ServiceTicketDraft> {
  const { data } = await http.post<ServiceTicketDraft>("/tickets/draft", { message });
  return data;
}

export async function submitServiceTicket(ticket: ServiceTicketDraft): Promise<SubmitTicketResponse> {
  const { data } = await http.post<SubmitTicketResponse>("/tickets", ticket);
  return data;
}

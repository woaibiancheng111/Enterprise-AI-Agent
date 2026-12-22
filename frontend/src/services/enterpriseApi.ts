import { isAxiosError } from "axios";
import type {
  EmployeeListResponse,
  EmployeeOverviewResponse,
  GatewayAuditListResponse,
  GatewayCitation,
  GatewayPolicyCard,
  GatewayToolResponse,
  LoginResponse,
  McpStatus,
  McpToolCard,
  OperationsMetricsResponse,
  ReviewRequest,
  ReviewResponse,
  ServiceTicketDraft,
  SubmitLeaveRequest,
  SubmitApplicationResponse,
  SubmitReimbursementRequest,
  SubmitTicketResponse,
  UserAccount,
  UserAccountListResponse,
  UserProfile,
  UserRole,
  WorkflowApplicationListResponse
} from "../types/enterprise";
import { http, setAuthToken } from "./http";

export { getAuthToken, clearAuthToken } from "./http";

export function extractErrorMessage(error: unknown): string {
  if (isAxiosError(error)) {
    const data = error.response?.data;
    if (data?.message) return data.message;
    if (data?.error) return data.error;
    if (error.response?.status) return `请求失败（HTTP ${error.response.status}）`;
    if (error.code === "ECONNABORTED") return "请求超时，请稍后重试。";
    return error.message || "网络请求失败，请稍后重试。";
  }
  return error instanceof Error ? error.message : "未知错误";
}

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

export async function employeeImportTemplate(): Promise<Blob> {
  const { data } = await http.get<Blob>("/admin/employees/template", { responseType: "blob" });
  return data;
}

export async function importEmployees(file: File): Promise<number> {
  const form = new FormData();
  form.append("file", file);
  const { data } = await http.post<{ imported: number }>("/admin/employees/import", form);
  return data.imported;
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

export async function checkHealth() {
  const { data } = await http.get<{ status: string; service: string; demo: boolean; searchMode: "bm25" | "hybrid" }>(
    "/enterprise/health", { timeout: 5000 }
  );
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

export async function getAuditTrace(traceId: string, signal: AbortSignal): Promise<GatewayAuditListResponse> {
  const { data } = await http.get<GatewayAuditListResponse>("/audit/trace", { params: { traceId }, signal });
  return data;
}

export async function listToolAuditLogs(filters: {
  domain?: string;
  toolName?: string;
  employeeId?: string;
  limit: number;
}): Promise<GatewayAuditListResponse> {
  const { data } = await http.get<GatewayAuditListResponse>("/audit/tool-calls", {
    params: filters
  });
  return data;
}

export async function getOperationsMetrics(days = 7): Promise<OperationsMetricsResponse> {
  const { data } = await http.get<OperationsMetricsResponse>("/enterprise/metrics", { params: { days } });
  return data;
}

export async function getMcpStatus(): Promise<McpStatus> {
  const { data } = await http.get<McpStatus>("/mcp/status");
  return data;
}

export async function listMcpTools(): Promise<McpToolCard[]> {
  const { data } = await http.get<{ success: boolean; tools: McpToolCard[] }>("/mcp/tools");
  return data.tools;
}

export async function listSearchableDocuments(): Promise<string[]> {
  const { data } = await http.get<string[]>("/rag/documents");
  return data;
}

export async function streamPolicyAnswer(
  message: string,
  onChunk: (text: string) => void,
  onSources: (sources: GatewayCitation[]) => void,
  signal: AbortSignal
): Promise<void> {
  const { data } = await http.post<ReadableStream<BufferSource>>("/rag/chat/stream", { message }, {
    adapter: "fetch",
    responseType: "stream",
    headers: { Accept: "text/event-stream" },
    signal
  });
  const reader = data.pipeThrough(new TextDecoderStream()).getReader();
  let pending = "";
  try {
    // 一个网络分片可能跨越多个 SSE 事件，也可能只包含半个事件。
    while (true) {
      const { value, done } = await reader.read();
      if (done) throw new Error("制度查询中断，请重新提问。");
      const events = (pending + value).split(/\r?\n\r?\n/);
      pending = events.pop() || "";
      for (const event of events) {
        const lines = event.split(/\r?\n/);
        const type = lines.find(line => line.startsWith("event:"))?.slice(6).trim();
        const payload = lines.filter(line => line.startsWith("data:"))
          .map(line => line.slice(5)).join("\n");
        if (type === "done") return;
        if (type === "error") throw new Error(payload || "制度查询失败，请稍后重试。");
        if (type === "sources") onSources(JSON.parse(payload));
        if (type === "chunk") onChunk(payload);
      }
    }
  } finally {
    await reader.cancel();
  }
}

// ==================== 知识库管理 ====================

export interface DocumentRevision {
  revision: number;
  filename: string;
  audience: "ALL" | "HR" | "FINANCE" | "ADMIN";
  deleted: boolean;
  author: string;
  publishedAt: string;
}

export interface DocumentListResponse {
  history: DocumentRevision[];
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

export async function restoreDocument(version: DocumentRevision): Promise<UploadResponse> {
  const { data } = await http.post<UploadResponse>("/knowledge/restore/" + version.revision, null,
    { params: { filename: version.filename } });
  return data;
}

export async function uploadDocument(file: File, audience = ""): Promise<UploadResponse> {
  const formData = new FormData();
  formData.append("file", file);
  if (audience) formData.append("audience", audience);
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

export async function reloadKnowledgeBase(): Promise<{ success: boolean; message: string }> {
  const { data } = await http.post<{ success: boolean; message: string }>("/knowledge/reload");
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

export async function submitLeaveApplication(request: SubmitLeaveRequest): Promise<SubmitApplicationResponse> {
  const { data } = await http.post<SubmitApplicationResponse>("/workflow/leave", request);
  return data;
}

export async function submitReimbursement(request: SubmitReimbursementRequest): Promise<SubmitApplicationResponse> {
  const { data } = await http.post<SubmitApplicationResponse>("/workflow/reimbursement", request);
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

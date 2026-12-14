import axios from "axios";
import type {
  DigitalTeamResponse,
  EmployeeListResponse,
  EmployeeOverviewResponse,
  LoginResponse,
  McpStatus,
  McpToolCard,
  ReviewRequest,
  ReviewResponse,
  SubmitLeaveRequest,
  SubmitApplicationResponse,
  SubmitReimbursementRequest,
  SubmitTicketResponse,
  TicketResponse,
  UserProfile,
  WorkflowApplicationListResponse,
  OperationsMetricsResponse,
  ToolCallAuditResponse
} from "../types/enterprise";

const API_BASE_PATH = import.meta.env.VITE_API_BASE_PATH || "/api";
const TOKEN_STORAGE_KEY = "enterprise_ai_agent_token";

const http = axios.create({
  baseURL: API_BASE_PATH,
  timeout: 60000
});

http.interceptors.request.use((config) => {
  const token = getAuthToken();
  if (token) {
    config.headers.Authorization = `Bearer ${token}`;
  }
  return config;
});

export function getAuthToken(): string {
  return localStorage.getItem(TOKEN_STORAGE_KEY) || "";
}

export function setAuthToken(token: string): void {
  localStorage.setItem(TOKEN_STORAGE_KEY, token);
}

export function clearAuthToken(): void {
  localStorage.removeItem(TOKEN_STORAGE_KEY);
}

export async function login(username: string, password: string): Promise<LoginResponse> {
  const { data } = await http.post<LoginResponse>("/auth/login", { username, password });
  setAuthToken(data.token);
  return data;
}

export async function getCurrentUser(): Promise<UserProfile> {
  const { data } = await http.get<UserProfile>("/auth/me");
  return data;
}

export async function getOperationsMetrics(days = 7): Promise<OperationsMetricsResponse> {
  const { data } = await http.get<OperationsMetricsResponse>("/enterprise/metrics", { params: { days } });
  return data;
}

export async function listToolAuditLogs(
  toolName = "",
  employeeId = "",
  limit = 50
): Promise<ToolCallAuditResponse> {
  const { data } = await http.get<ToolCallAuditResponse>("/audit/tool-calls", {
    params: { toolName: toolName || undefined, employeeId: employeeId || undefined, limit }
  });
  return data;
}

export function extractErrorMessage(error: unknown): string {
  if (axios.isAxiosError(error)) {
    const data = error.response?.data as { message?: string; error?: string } | undefined;
    if (data?.message) return data.message;
    if (data?.error) return data.error;
    if (error.response?.status) return `请求失败（HTTP ${error.response.status}）`;
    return error.message || "网络请求失败，请稍后重试。";
  }
  return error instanceof Error ? error.message : "未知错误";
}

export async function submitServiceTicket(ticket: TicketResponse): Promise<SubmitTicketResponse> {
  const { data } = await http.post<SubmitTicketResponse>("/enterprise/ticket/submit", ticket);
  return data;
}

export async function requestDigitalTeam(
  message: string,
  chatId: string,
  topK?: number
): Promise<DigitalTeamResponse> {
  const { data } = await http.post<DigitalTeamResponse>("/enterprise/team-chat", { message, chatId, topK });
  return data;
}

export async function streamPolicyAnswer(
  message: string,
  chatId: string,
  onChunk: (text: string) => void,
  signal: AbortSignal
): Promise<void> {
  const { data } = await http.get<ReadableStream<BufferSource>>("/enterprise/rag-chat/stream", {
    adapter: "fetch",
    responseType: "stream",
    params: { message, chatId },
    signal
  });
  const reader = data.pipeThrough(new TextDecoderStream()).getReader();
  let pending = "";
  try {
    // 按 SSE 空行分隔事件，单次读取可能只包含部分事件，也可能包含多个事件。
    while (true) {
      const { value, done } = await reader.read();
      if (done) throw new Error("制度查询中断，请重新提问。");
      const events = (pending + value).split(/\r?\n\r?\n/);
      pending = events.pop() || "";
      for (const event of events) {
        const lines = event.split(/\r?\n/);
        if (lines.some(line => /^event: *done$/.test(line))) return;
        const text = lines.filter(line => line.startsWith("data:"))
          .map(line => line.replace(/^data: ?/, "")).join("\n");
        if (text) onChunk(text);
      }
    }
  } finally {
    await reader.cancel();
  }
}

export async function getMcpStatus(): Promise<McpStatus> {
  const { data } = await http.get<McpStatus>("/mcp/status");
  return data;
}

export async function listMcpTools(): Promise<McpToolCard[]> {
  const { data } = await http.get<{ success: boolean; tools: McpToolCard[] }>("/mcp/tools");
  return data.tools;
}

// ==================== 知识库管理 API ====================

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
    headers: {
      "Content-Type": "multipart/form-data"
    }
  });
  return data;
}

export async function deleteDocument(filename: string): Promise<{ success: boolean; message: string }> {
  const { data } = await http.delete<{ success: boolean; message: string }>(`/knowledge/file/${encodeURIComponent(filename)}`);
  return data;
}

export async function reloadKnowledgeBase(): Promise<{ success: boolean; message: string }> {
  const { data } = await http.post<{ success: boolean; message: string }>("/knowledge/reload");
  return data;
}

// ==================== 审批管理 API ====================

export async function listWorkflowApplications(
  type: "all" | "leave" | "reimbursement",
  status: "all" | "PENDING" | "APPROVED" | "REJECTED"
): Promise<WorkflowApplicationListResponse> {
  const { data } = await http.get<WorkflowApplicationListResponse>("/workflow/applications", {
    params: { type, status }
  });
  return data;
}

export async function submitLeaveApplication(
  request: SubmitLeaveRequest
): Promise<SubmitApplicationResponse> {
  const { data } = await http.post<SubmitApplicationResponse>("/workflow/leave", request);
  return data;
}

export async function submitReimbursement(
  request: SubmitReimbursementRequest
): Promise<SubmitApplicationResponse> {
  const { data } = await http.post<SubmitApplicationResponse>("/workflow/reimbursement", request);
  return data;
}

export async function reviewLeaveApplication(
  applicationId: string,
  request: ReviewRequest
): Promise<ReviewResponse> {
  const { data } = await http.post<ReviewResponse>(`/workflow/leave/${encodeURIComponent(applicationId)}/review`, request);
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

// ==================== 员工视图 API ====================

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

export type ReimbursementType = "TRAVEL" | "MEAL" | "TRANSPORT" | "OFFICE" | "OTHER";

export interface SubmitReimbursementRequest {
  employeeId: string;
  type: ReimbursementType;
  amount: number;
  description: string;
  invoiceNumber?: string;
}

export interface TicketResponse {
  ticketId: string;
  employeeName: string;
  employeeId: string | null;
  department: string;
  requirementType: string;
  title: string;
  description: string;
  priority: string;
  status: string;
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
  ticket: TicketResponse;
  submittedAt: string;
}

export interface SentimentSignal {
  score: number;
  riskLevel: "LOW" | "MEDIUM" | "HIGH" | string;
  signals: string[];
}

export interface RouteDecision {
  routeType: string;
  priority: string;
  assignee: string;
  reason: string;
}

export interface CitationCard {
  sourceFile: string;
  sourceType: string;
  score: number;
  highlight: string;
  chunkIndex: number;
}

export interface AgentStep {
  code: string;
  name: string;
  title: string;
  status: string;
  summary: string;
  output: string;
}

export interface TrackerInsight {
  knowledgeGap: boolean;
  actions: string[];
}

export interface DigitalTeamResponse {
  success: boolean;
  chatId: string;
  query: string;
  rewrittenQuery: string;
  intentType: string;
  sentiment: SentimentSignal;
  route: RouteDecision;
  citations: CitationCard[];
  steps: AgentStep[];
  tracker: TrackerInsight;
  answer: string;
  ticket?: TicketResponse | null;
  elapsedMs: number;
  createdAt: string;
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

export interface ChatMessage {
  id: string;
  role: "user" | "assistant";
  text: string;
  error?: string;
  references?: string;
  teamResponse?: DigitalTeamResponse;
}

export interface UserProfile {
  userId: string;
  username: string;
  employeeId: string | null;
  displayName: string;
  role: "EMPLOYEE" | "HR" | "ADMIN" | string;
}

export interface LoginResponse {
  token: string;
  expiresAt: number;
  user: UserProfile;
}

export type WorkflowApplicationType = "leave" | "reimbursement";
export type WorkflowApplicationStatus = "PENDING" | "APPROVED" | "REJECTED";

export interface WorkflowApplication {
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

export interface SubmitLeaveRequest {
  employeeId: string;
  leaveType: "ANNUAL" | "SICK" | "PERSONAL" | "MARRIAGE" | "MATERNITY";
  startDate: string;
  endDate: string;
  reason: string;
  autoApprove: boolean;
}

export interface ReviewResponse {
  success: boolean;
  message: string;
  application: WorkflowApplication;
}

export interface SubmitApplicationResponse {
  success: boolean;
  message: string;
  application: WorkflowApplication | null;
}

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

export interface ToolCallAuditLog {
  id: number;
  toolName: string;
  domain: string;
  actorId: string;
  targetEmployeeId: string | null;
  inputJson: string | null;
  resultSummary: string | null;
  success: boolean;
  createdAt: string;
}

export interface ToolCallAuditResponse {
  success: boolean;
  count: number;
  logs: ToolCallAuditLog[];
}

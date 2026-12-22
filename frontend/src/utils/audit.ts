import type { GatewayAuditLog } from "../types/enterprise";

const riskNames: Record<string, string> = { LOW: "低风险", MEDIUM: "中风险", HIGH: "高风险" };
const decisionNames: Record<string, string> = { ALLOW: "已放行", DENY: "已拦截", NEED_CONFIRMATION: "需确认" };
const eventNames: Record<string, string> = {
  POLICY_DECISION: "网关决策", TOOL_INVOCATION: "业务工具调用", TOOL_EXECUTION: "确认与执行结果",
  KNOWLEDGE_RESPONSE: "制度问答", CONFIRMATION_CANCELLED: "用户取消",
  CONFIRMATION_REJECTED: "确认复核未通过", TOOL_LAYER_DENY: "业务层拒绝"
};

export function riskLabel(risk: string): string {
  return riskNames[risk] || risk;
}

export function decisionLabel(decision: string): string {
  return decisionNames[decision] || decision;
}

export function eventLabel(event: string | null): string {
  return event ? eventNames[event] || event : "业务调用";
}

export function resultLabel(log: GatewayAuditLog): string {
  if (log.executionStatus === "CANCELLED") return "已取消";
  if (log.executionStatus === "PENDING_CONFIRMATION") return "待确认";
  if (log.gatewayDecision === "DENY") return "已拦截";
  if (log.executionStatus === "NOT_EXECUTED") return "未执行";
  return log.success ? "成功" : "失败";
}

export function resultTone(log: GatewayAuditLog): string {
  if (log.executionStatus === "CANCELLED" || log.executionStatus === "PENDING_CONFIRMATION") return "result-neutral";
  return log.success ? "result-success" : "result-failed";
}

export function prettyJson(value: string | null): string {
  if (!value) return "暂无记录";
  try {
    return JSON.stringify(JSON.parse(value), null, 2);
  } catch {
    return value;
  }
}

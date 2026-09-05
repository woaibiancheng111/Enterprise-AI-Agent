<template>
  <div :class="['page', { 'auth-page': !currentUser }]">
    <section v-if="!currentUser" class="panel login-panel">
      <div class="brand login-brand">
        <span class="brand-dot"></span>
        <div>
          <h1>Enterprise AI Agent</h1>
          <p class="subtitle">请登录后使用企业 AI 助手</p>
        </div>
      </div>
      <form class="login-form" @submit.prevent="onLogin">
        <label class="field">
          <span>账号</span>
          <input v-model="loginForm.username" autocomplete="username" placeholder="zhangsan" />
        </label>
        <label class="field">
          <span>密码</span>
          <input v-model="loginForm.password" type="password" autocomplete="current-password" placeholder="123456" />
        </label>
        <button type="submit" class="primary-btn" :disabled="loginLoading">
          {{ loginLoading ? "登录中..." : "登录" }}
        </button>
        <p v-if="loginError" class="login-error">{{ loginError }}</p>
      </form>
      <div class="demo-users">
        <span>演示账号</span>
        <button type="button" @click="fillDemoUser('zhangsan')">张三</button>
        <button type="button" @click="fillDemoUser('hr_admin')">HR</button>
        <button type="button" @click="fillDemoUser('admin')">管理员</button>
      </div>
    </section>

    <aside v-else class="panel left-panel">
      <div class="brand">
        <span class="brand-dot"></span>
        <div>
          <h1>Enterprise AI Agent</h1>
          <p class="subtitle">企业 AI 数字团队工作台</p>
        </div>
      </div>

      <section class="card user-card">
        <h2>当前账号</h2>
        <div class="user-profile">
          <span>{{ currentUser.displayName.slice(0, 1) }}</span>
          <div>
            <strong>{{ currentUser.displayName }}</strong>
            <p>{{ currentUser.role }} · {{ currentUser.employeeId || "全局权限" }}</p>
          </div>
        </div>
        <button type="button" class="secondary-btn logout-btn" @click="onLogout">退出登录</button>
      </section>

      <section class="card primary-service-card">
        <h2>{{ canManageWorkflow ? "服务类型" : "AI 办事助手" }}</h2>
        <div class="mode-grid">
          <button
            v-for="item in visibleCapabilities"
            :key="item.key"
            type="button"
            :class="['mode-btn', { active: selectedMode === item.key }]"
            @click="onSelectMode(item.key)"
          >
            {{ item.name }}
          </button>
        </div>
      </section>

      <details v-if="!canManageWorkflow" class="card advanced-service-card">
        <summary>高级能力</summary>
        <div class="mode-grid">
          <button
            v-for="item in employeeAdvancedCapabilities"
            :key="item.key"
            type="button"
            :class="['mode-btn', { active: selectedMode === item.key }]"
            @click="onSelectMode(item.key)"
          >
            {{ item.name }}
          </button>
        </div>
      </details>

      <section class="card">
        <h2>{{ canManageWorkflow ? "后台管理" : "员工服务" }}</h2>
        <div class="mode-grid">
          <button
            type="button"
            :class="['mode-btn', { active: isEmployeeMode }]"
            @click="onSelectEmployeeView"
          >
            员工视图
          </button>
          <button
            v-if="canManageWorkflow"
            type="button"
            :class="['mode-btn', { active: isWorkflowMode }]"
            @click="onSelectWorkflow"
          >
            审批管理
          </button>
          <button
            v-if="canManageWorkflow"
            type="button"
            :class="['mode-btn', { active: isMetricsMode }]"
            @click="onSelectMetrics"
          >
            运营看板
          </button>
        </div>
      </section>

      <section class="card service-status-card">
        <h2>服务状态</h2>
        <div class="health-row">
          <button type="button" class="secondary-btn" @click="onHealthCheck">
            刷新状态
          </button>
          <p :class="['status-text', healthStatusClass]">{{ healthText }}</p>
        </div>
      </section>

      <section v-if="canManageKnowledgeBase" class="card">
        <h2>知识库管理</h2>
        <KnowledgeBaseUpload />
      </section>
    </aside>

    <main v-if="currentUser" class="panel chat-panel">
      <header class="chat-header">
        <div>
          <h2>{{ workspaceTitle }}</h2>
          <p>{{ workspaceDescription }}</p>
        </div>
        <div class="header-actions">
          <span class="mode-chip">{{ workspaceModeChip }}</span>
          <span v-if="isStreaming" class="streaming-chip">
            <span class="streaming-dot"></span>
            处理中
          </span>
        </div>
      </header>

      <section v-if="isMetricsMode" class="metrics-panel">
        <div class="metrics-toolbar">
          <div>
            <span class="console-eyebrow">OPERATIONS / OBSERVABILITY</span>
            <h3>运营指标</h3>
            <p>{{ metrics?.from || "--" }} 至 {{ metrics?.to || "--" }} · 数据按日历窗口聚合</p>
          </div>
          <div class="metrics-actions">
            <select v-model.number="metricsDays" aria-label="指标时间范围" @change="refreshMetrics">
              <option :value="7">近 7 天</option>
              <option :value="30">近 30 天</option>
              <option :value="90">近 90 天</option>
            </select>
            <button type="button" class="secondary-btn" :disabled="metricsLoading" @click="refreshMetrics">
              {{ metricsLoading ? "刷新中..." : "刷新" }}
            </button>
          </div>
        </div>
        <p v-if="metricsError" class="workflow-message error">{{ metricsError }}</p>
        <template v-if="metrics">
          <div class="metrics-kpis">
            <article><span>工具调用</span><strong>{{ metrics.toolCalls.total }}</strong><em>{{ formatPercent(metrics.toolCalls.successful, metrics.toolCalls.total) }} 成功</em></article>
            <article><span>工单处理</span><strong>{{ metrics.tickets.total }}</strong><em>{{ metrics.tickets.byStatus.OPEN || 0 }} 待处理</em></article>
            <article><span>审批申请</span><strong>{{ metrics.approvals.total }}</strong><em>{{ metrics.approvals.byStatus.PENDING || 0 }} 待审批</em></article>
            <article><span>失败调用</span><strong class="danger-number">{{ metrics.toolCalls.failed }}</strong><em>需关注异常链路</em></article>
          </div>
          <div class="metrics-grid">
            <section class="metrics-card">
              <div class="console-section-title"><span>TOP TOOLS</span><strong>工具使用排行</strong></div>
              <div v-if="metrics.topTools.length" class="tool-ranking">
                <div v-for="(tool, index) in metrics.topTools" :key="tool.toolName" class="tool-row">
                  <b>{{ String(index + 1).padStart(2, "0") }}</b><span>{{ tool.toolName }}</span><div class="tool-bar"><i :style="{ width: `${toolBarWidth(tool.total)}%` }"></i></div><strong>{{ tool.total }}</strong><em>{{ formatPercent(tool.successful, tool.total) }}</em>
                </div>
              </div>
              <p v-else class="empty-hint">暂无工具调用数据</p>
            </section>
            <section class="metrics-card">
              <div class="console-section-title"><span>STATUS DISTRIBUTION</span><strong>业务状态</strong></div>
              <div class="status-summary">
                <div><span>审批通过</span><strong>{{ metrics.approvals.byStatus.APPROVED || 0 }}</strong></div>
                <div><span>审批驳回</span><strong>{{ metrics.approvals.byStatus.REJECTED || 0 }}</strong></div>
                <div><span>工单已关闭</span><strong>{{ (metrics.tickets.byStatus.CLOSED || 0) + (metrics.tickets.byStatus.RESOLVED || 0) }}</strong></div>
              </div>
              <div class="metrics-health"><span class="health-dot"></span><div><strong>治理链路正常</strong><p>审计日志持续记录工具与审批操作</p></div></div>
            </section>
          </div>
        </template>
      </section>
      <section v-else-if="!isWorkflowMode && !isEmployeeMode" class="team-cockpit">
        <div class="agent-roster">
          <article
            v-for="agent in agentRoster"
            :key="agent.code"
            :class="['agent-tile', agent.code, { active: activeAgentCodes.includes(agent.code) }]"
          >
            <span class="agent-avatar">{{ agent.avatar }}</span>
            <div>
              <strong>{{ agent.name }}</strong>
              <p>{{ agent.title }}</p>
            </div>
          </article>
        </div>
        <div v-if="activeTeamResponse" class="route-strip">
          <div>
            <span>意图</span>
            <strong>{{ activeTeamResponse?.intentType }}</strong>
          </div>
          <div>
            <span>风险</span>
            <strong :class="['risk-text', activeTeamResponse?.sentiment.riskLevel.toLowerCase()]">
              {{ activeTeamResponse?.sentiment.riskLevel }} · {{ activeTeamResponse?.sentiment.score }}
            </strong>
          </div>
          <div>
            <span>路由</span>
            <strong>{{ activeTeamResponse?.route.priority }} / {{ activeTeamResponse?.route.assignee }}</strong>
          </div>
          <div>
            <span>耗时</span>
            <strong>{{ activeTeamResponse?.elapsedMs }}ms</strong>
          </div>
        </div>
        <div v-else-if="selectedMode === 'mcp'" class="mcp-strip">
          <div>
            <span>MCP Server</span>
            <strong>{{ mcpStatus?.serverName || "未连接" }}</strong>
          </div>
          <div>
            <span>工具数量</span>
            <strong>{{ mcpStatus?.toolCount ?? mcpTools.length }}</strong>
          </div>
          <button type="button" class="secondary-btn" @click="refreshMcpInfo">刷新 MCP</button>
        </div>
      </section>

      <section v-else-if="isEmployeeMode" :class="['employee-panel', { 'self-service-panel': !canManageWorkflow }]">
        <aside v-if="canManageWorkflow" class="employee-directory">
          <div class="console-section-title">
            <span>EMPLOYEE DIRECTORY</span>
            <strong>员工档案</strong>
          </div>
          <div class="directory-search">
            <input
              v-model.trim="employeeSearch"
              placeholder="搜索工号、姓名、邮箱、岗位"
              @keydown.enter.prevent="refreshEmployeeDirectory"
            />
            <select v-model="employeeDepartmentFilter" @change="refreshEmployeeDirectory">
              <option value="all">全部部门</option>
              <option v-for="department in employeeDepartments" :key="department" :value="department">
                {{ department }}
              </option>
            </select>
            <button type="button" class="secondary-btn" :disabled="employeeLoading" @click="refreshEmployeeDirectory">
              查询
            </button>
          </div>
          <div class="directory-list">
            <button
              v-for="employee in employeeDirectory"
              :key="employee.employeeId"
              type="button"
              :class="['directory-item', { active: selectedEmployeeId === employee.employeeId }]"
              @click="selectEmployee(employee.employeeId)"
            >
              <span>{{ employee.name.slice(0, 1) }}</span>
              <div>
                <strong>{{ employee.name }} · {{ employee.employeeId }}</strong>
                <p>{{ employee.department }} / {{ employee.position }}</p>
              </div>
            </button>
            <p v-if="!employeeLoading && employeeDirectory.length === 0" class="empty-hint">暂无员工数据</p>
          </div>
        </aside>

        <section class="employee-overview">
          <div class="employee-toolbar">
            <div>
              <span>{{ canManageWorkflow ? "EMPLOYEE VIEW" : "SELF SERVICE" }}</span>
              <h3>{{ employeeOverview?.employee?.name || "员工视图" }}</h3>
            </div>
            <button type="button" class="secondary-btn" :disabled="employeeLoading" @click="refreshEmployeeView">
              {{ employeeLoading ? "刷新中..." : "刷新" }}
            </button>
          </div>

          <p v-if="employeeMessage" class="workflow-message error">{{ employeeMessage }}</p>

          <template v-if="employeeOverview?.employee">
            <div class="employee-dashboard">
              <section class="employee-profile-card">
                <div class="employee-avatar-lg">{{ employeeOverview.employee.name.slice(0, 1) }}</div>
                <div>
                  <span class="employee-profile-label">{{ canManageWorkflow ? "员工档案" : "我的档案" }}</span>
                  <h3>{{ employeeOverview.employee.name }}</h3>
                  <p>{{ employeeOverview.employee.employeeId }} · {{ employeeOverview.employee.department }} · {{ employeeOverview.employee.position }}</p>
                  <div class="employee-contact">
                    <span>{{ employeeOverview.employee.email }}</span>
                    <span>{{ employeeOverview.employee.phone }}</span>
                    <span>入职 {{ employeeOverview.employee.joinDate }}</span>
                  </div>
                </div>
              </section>

              <section class="employee-summary-card">
                <span>待处理申请</span>
                <strong>{{ employeeOverview.summary.pending }}</strong>
                <p>{{ employeeOverview.summary.pending > 0 ? "有申请正在等待审批" : "当前没有等待审批的申请" }}</p>
              </section>
            </div>

            <div v-if="!canManageWorkflow" class="oa-action-panel">
              <button type="button" @click="startEmployeeOaChat('leave')">
                <span>请</span>
                <div>
                  <strong>请假</strong>
                  <p>直接说“明天请 1 天年假”，系统会校验余额并提交</p>
                </div>
              </button>
              <button type="button" @click="startEmployeeOaChat('reimbursement')">
                <span>报</span>
                <div>
                  <strong>报销</strong>
                  <p>填写金额和类型，生成待审批报销申请</p>
                </div>
              </button>
              <button type="button" @click="startEmployeeOaChat('policy')">
                <span>查</span>
                <div>
                  <strong>查制度</strong>
                  <p>查询请假、报销和材料要求</p>
                </div>
              </button>
            </div>

            <div class="leave-balance-grid">
              <article>
                <span>年假</span>
                <strong>{{ employeeOverview.leaveBalance?.annualLeave ?? 0 }}</strong>
                <em>天可用</em>
              </article>
              <article>
                <span>病假</span>
                <strong>{{ employeeOverview.leaveBalance?.sickLeave ?? 0 }}</strong>
                <em>天可用</em>
              </article>
              <article>
                <span>婚假</span>
                <strong>{{ employeeOverview.leaveBalance?.marriageLeave ?? 0 }}</strong>
                <em>天可用</em>
              </article>
              <article>
                <span>产假</span>
                <strong>{{ employeeOverview.leaveBalance?.maternityLeave ?? 0 }}</strong>
                <em>天可用</em>
              </article>
            </div>

            <div class="application-board">
              <div class="console-section-title">
                <span>APPLICATIONS</span>
                <strong>申请记录</strong>
              </div>
              <div class="application-list">
                <article
                  v-for="application in employeeOverview.applications"
                  :key="`${application.type}-${application.applicationId}`"
                  class="application-card"
                >
                  <div>
                    <span :class="['status-pill', application.status.toLowerCase()]">
                      {{ statusLabel(application.status) }}
                    </span>
                    <strong>{{ workflowTypeLabel(application.type) }} · {{ application.applicationId }}</strong>
                    <p>{{ applicationSummary(application) }}</p>
                    <p>{{ application.description }}</p>
                  </div>
                  <footer>
                    <span>提交 {{ application.applyDate }}</span>
                    <span v-if="application.reviewedAt">审批 {{ application.reviewedAt }}</span>
                    <span v-if="application.reviewComment">意见：{{ application.reviewComment }}</span>
                  </footer>
                </article>
                <p v-if="employeeOverview.applications.length === 0" class="empty-hint">暂无申请记录</p>
              </div>
            </div>
          </template>
        </section>
      </section>

      <section v-else class="workflow-panel">
        <div class="admin-kpis">
          <article>
            <span>待审批</span>
            <strong>{{ workflowStats.pending }}</strong>
          </article>
          <article>
            <span>已通过</span>
            <strong>{{ workflowStats.approved }}</strong>
          </article>
          <article>
            <span>已驳回</span>
            <strong>{{ workflowStats.rejected }}</strong>
          </article>
          <article>
            <span>申请总数</span>
            <strong>{{ workflowStats.total }}</strong>
          </article>
        </div>

        <div class="admin-console">
          <section class="admin-list-panel">
            <div class="workflow-toolbar">
              <div class="workflow-filters">
                <label>
                  <span>类型</span>
                  <select v-model="workflowTypeFilter" @change="refreshWorkflowApplications">
                    <option value="all">全部</option>
                    <option value="leave">请假</option>
                    <option value="reimbursement">报销</option>
                  </select>
                </label>
                <label>
                  <span>状态</span>
                  <select v-model="workflowStatusFilter" @change="refreshWorkflowApplications">
                    <option value="all">全部</option>
                    <option value="PENDING">待审批</option>
                    <option value="APPROVED">已通过</option>
                    <option value="REJECTED">已驳回</option>
                  </select>
                </label>
              </div>
              <button type="button" class="secondary-btn" :disabled="workflowLoading" @click="refreshWorkflowApplications">
                {{ workflowLoading ? "刷新中..." : "刷新" }}
              </button>
            </div>

            <p v-if="workflowMessage" :class="['workflow-message', workflowMessageType]">{{ workflowMessage }}</p>

            <div class="workflow-table-wrap">
              <table class="workflow-table">
                <thead>
                  <tr>
                    <th>申请</th>
                    <th>员工</th>
                    <th>内容</th>
                    <th>状态</th>
                    <th>审批</th>
                    <th>操作</th>
                  </tr>
                </thead>
                <tbody>
                  <tr v-if="!workflowLoading && workflowApplications.length === 0">
                    <td colspan="6" class="empty-cell">暂无符合条件的申请</td>
                  </tr>
                  <tr
                    v-for="application in workflowApplications"
                    :key="`${application.type}-${application.applicationId}`"
                    :class="{ selected: selectedWorkflowApplication?.applicationId === application.applicationId && selectedWorkflowApplication?.type === application.type }"
                    @click="selectedWorkflowApplication = application"
                  >
                    <td>
                      <strong>{{ application.applicationId }}</strong>
                      <span>{{ workflowTypeLabel(application.type) }} · {{ application.applyDate }}</span>
                    </td>
                    <td>
                      <strong>{{ application.employeeName || application.employeeId }}</strong>
                      <span>{{ application.department || application.employeeId }}</span>
                    </td>
                    <td>
                      <strong>{{ applicationSummary(application) }}</strong>
                      <span>{{ application.description }}</span>
                    </td>
                    <td>
                      <span :class="['status-pill', application.status.toLowerCase()]">
                        {{ statusLabel(application.status) }}
                      </span>
                    </td>
                    <td>
                      <strong>{{ application.reviewerId || "未审批" }}</strong>
                      <span>{{ application.reviewComment || "暂无审批意见" }}</span>
                    </td>
                    <td>
                      <div class="workflow-actions" @click.stop>
                        <button
                          v-if="application.status === 'PENDING'"
                          type="button"
                          class="approve-btn"
                          @click="openReviewDialog(application, 'APPROVED')"
                        >
                          通过
                        </button>
                        <button
                          v-if="application.status === 'PENDING'"
                          type="button"
                          class="reject-btn"
                          @click="openReviewDialog(application, 'REJECTED')"
                        >
                          驳回
                        </button>
                        <span v-if="application.status !== 'PENDING'" class="done-text">已处理</span>
                      </div>
                    </td>
                  </tr>
                </tbody>
              </table>
            </div>
          </section>

          <aside class="admin-detail-panel">
            <div class="console-section-title">
              <span>APPLICATION DETAIL</span>
              <strong>审批详情</strong>
            </div>
            <template v-if="selectedWorkflowApplication">
              <div class="detail-row">
                <span>申请编号</span>
                <strong>{{ selectedWorkflowApplication.applicationId }}</strong>
              </div>
              <div class="detail-row">
                <span>员工</span>
                <strong>{{ selectedWorkflowApplication.employeeName }} / {{ selectedWorkflowApplication.employeeId }}</strong>
              </div>
              <div class="detail-row">
                <span>业务类型</span>
                <strong>{{ workflowTypeLabel(selectedWorkflowApplication.type) }} · {{ selectedWorkflowApplication.applicationType }}</strong>
              </div>
              <div class="detail-row">
                <span>申请内容</span>
                <strong>{{ applicationSummary(selectedWorkflowApplication) }}</strong>
              </div>
              <div class="detail-row">
                <span>说明</span>
                <p>{{ selectedWorkflowApplication.description }}</p>
              </div>
              <div class="detail-row">
                <span>审批状态</span>
                <strong>{{ statusLabel(selectedWorkflowApplication.status) }}</strong>
              </div>
              <div class="detail-row">
                <span>审批意见</span>
                <p>{{ selectedWorkflowApplication.reviewComment || "暂无审批意见" }}</p>
              </div>
            </template>
            <p v-else class="empty-hint">选择一条申请查看详情</p>
          </aside>
        </div>
      </section>

      <div v-if="!isWorkflowMode && !isEmployeeMode && !isMetricsMode" class="quick-prompts">
        <button
          v-for="prompt in quickPrompts"
          :key="prompt"
          type="button"
          class="prompt-chip"
          @click="onUsePrompt(prompt)"
        >
          {{ prompt }}
        </button>
      </div>

      <div v-if="!isWorkflowMode && !isEmployeeMode && !isMetricsMode" class="message-list" ref="messageListRef">
        <article
          v-for="message in messages"
          :key="message.id"
          :class="['message', message.role, { streaming: message.streaming }]"
        >
          <header>{{ roleLabelMap[message.role] }}</header>
          <template v-if="message.ticket">
            <section class="ticket-card">
              <div class="ticket-card-header">
                <div>
                  <span>{{ message.ticket.ticketId }}</span>
                  <strong>{{ message.ticket.title }}</strong>
                  <p>{{ ticketSummaryText(message.ticket) }}</p>
                </div>
                <em>{{ message.ticket.priority }}</em>
              </div>
              <div v-if="message.ticket.missingFields.length > 0" class="ticket-next-input">
                <div>
                  <span>现在需要你补充</span>
                  <strong>{{ message.ticket.missingFields.join("、") }}</strong>
                </div>
                <button type="button" class="secondary-btn" @click="handleTicketFollowup(message.ticket)">
                  填写表单
                </button>
              </div>
              <div class="ticket-meta-grid">
                <article>
                  <span>状态</span>
                  <strong>{{ ticketStatusLabel(message.ticket.status) }}</strong>
                </article>
                <article>
                  <span>受理组</span>
                  <strong>{{ message.ticket.assigneeGroup }}</strong>
                </article>
                <article>
                  <span>SLA</span>
                  <strong>{{ message.ticket.sla }}</strong>
                </article>
                <article>
                  <span>申请人</span>
                  <strong>{{ message.ticket.employeeName }} · {{ message.ticket.employeeId || "未绑定" }}</strong>
                </article>
              </div>
              <p class="ticket-description">{{ message.ticket.description }}</p>
              <div class="ticket-columns">
                <div v-if="message.ticket.missingFields.length > 0" class="ticket-missing-panel">
                  <span>缺失字段</span>
                  <ul>
                    <li v-for="field in message.ticket.missingFields" :key="field">{{ field }}</li>
                  </ul>
                </div>
                <div>
                  <span>需要字段</span>
                  <ul>
                    <li v-for="field in message.ticket.requiredFields" :key="field">{{ field }}</li>
                  </ul>
                </div>
              </div>
              <div class="ticket-actions">
                <span>下一步</span>
                <ol>
                  <li v-for="item in message.ticket.actionItems" :key="item">{{ item }}</li>
                </ol>
              </div>
              <div v-if="message.ticket.status === 'READY_TO_SUBMIT'" class="ticket-submit-panel">
                <div>
                  <span>服务台提交</span>
                  <strong>确认后提交至{{ message.ticket.assigneeGroup }}</strong>
                </div>
                <button
                  type="button"
                  class="primary-btn"
                  :disabled="isTicketSubmitting(message.ticket.ticketId)"
                  @click="submitTicket(message.ticket)"
                >
                  {{ isTicketSubmitting(message.ticket.ticketId) ? "提交中..." : "提交服务台" }}
                </button>
              </div>
              <div v-else-if="message.ticket.status === 'SUBMITTED'" class="ticket-submitted-panel">
                <span>已提交</span>
                <strong>{{ message.ticket.assigneeGroup }}已接收</strong>
              </div>
              <p
                v-if="ticketSubmitMessages[message.ticket.ticketId]?.text"
                :class="['ticket-submit-message', ticketSubmitMessages[message.ticket.ticketId].type]"
              >
                {{ ticketSubmitMessages[message.ticket.ticketId].text }}
              </p>
            </section>
          </template>
          <pre v-else-if="message.isJson">{{ message.text }}</pre>
          <template v-else-if="message.role === 'assistant'">
            <div
              class="markdown-body"
              v-html="renderAssistantMarkdown(getAnswerText(message.text))"
            ></div>

            <details v-if="getReferenceText(message.text)" class="fold-card reference-card text-reference-card">
              <summary>
                <span>参考来源</span>
                <strong>查看引用依据</strong>
              </summary>
              <div
                class="markdown-body reference-markdown"
                v-html="renderAssistantMarkdown(getReferenceText(message.text))"
              ></div>
            </details>
          </template>
          <p v-else>{{ message.text }}</p>
          <span v-if="message.streaming" class="typing-cursor"></span>
        </article>
        <div v-if="isStreaming" class="thinking-indicator">
          <span class="thinking-dot"></span>
          <span class="thinking-dot"></span>
          <span class="thinking-dot"></span>
        </div>
      </div>

      <footer v-if="!isWorkflowMode && !isEmployeeMode && !isMetricsMode" class="chat-input">
        <textarea
          v-model.trim="inputMessage"
          ref="textareaRef"
          placeholder="请输入你的问题，例如：我想申请年假需要什么流程？"
          :disabled="isStreaming"
          @keydown.enter.exact.prevent="onSend"
        />
        <div class="input-actions">
          <span class="input-hint">
            {{ isStreaming ? '等待回复...' : 'Enter 发送，Shift + Enter 换行' }}
          </span>
          <button
            type="button"
            class="primary-btn"
            :disabled="isStreaming || !inputMessage"
            @click="onSend"
          >
            {{ isStreaming ? '处理中...' : '发送' }}
          </button>
        </div>
      </footer>
    </main>

    <div v-if="reviewDialog.application" class="modal-backdrop">
      <section class="review-dialog">
        <header>
          <div>
            <span>{{ reviewDialog.decision === 'APPROVED' ? '审批通过' : '审批驳回' }}</span>
            <strong>{{ reviewDialog.application.applicationId }}</strong>
          </div>
          <button type="button" class="icon-close-btn" @click="closeReviewDialog">×</button>
        </header>
        <textarea
          v-model.trim="reviewComment"
          placeholder="请输入审批意见"
          :disabled="reviewSubmitting"
        ></textarea>
        <footer>
          <button type="button" class="secondary-btn" :disabled="reviewSubmitting" @click="closeReviewDialog">
            取消
          </button>
          <button
            type="button"
            class="primary-btn"
            :disabled="reviewSubmitting || !reviewComment"
            @click="submitReview"
          >
            {{ reviewSubmitting ? "提交中..." : "确认提交" }}
          </button>
        </footer>
      </section>
    </div>

    <div v-if="ticketFormDialog.open" class="modal-backdrop" @click.self="closeTicketFormDialog">
      <form class="ticket-form-dialog" @submit.prevent="submitTicketForm">
        <header>
          <div>
            <span>补充工单信息</span>
            <strong>{{ ticketFormDialog.ticket?.ticketId }}</strong>
            <p>{{ ticketFormDialog.ticket?.title }}</p>
          </div>
          <button type="button" class="icon-close-btn" @click="closeTicketFormDialog">×</button>
        </header>

        <div class="ticket-form-grid">
          <label
            v-for="field in ticketFormDialog.fields"
            :key="field"
            :class="['field', 'ticket-form-field', { wide: isLongTicketField(field) }]"
          >
            <span>{{ field }}</span>
            <textarea
              v-if="isLongTicketField(field)"
              v-model.trim="ticketFormDialog.values[field]"
              :placeholder="ticketFieldPlaceholder(field)"
              rows="3"
            ></textarea>
            <input
              v-else
              v-model.trim="ticketFormDialog.values[field]"
              :type="ticketFieldInputType(field)"
              :placeholder="ticketFieldPlaceholder(field)"
            />
          </label>
        </div>

        <p v-if="ticketFormDialog.message" class="ticket-form-error">
          {{ ticketFormDialog.message }}
        </p>

        <footer>
          <button type="button" class="secondary-btn" :disabled="isStreaming" @click="closeTicketFormDialog">
            取消
          </button>
          <button type="submit" class="primary-btn" :disabled="isStreaming || !canSubmitTicketForm">
            {{ isStreaming ? "提交中..." : "提交补充" }}
          </button>
        </footer>
      </form>
    </div>

    <div v-if="leaveDialog.open" class="modal-backdrop">
      <form class="leave-dialog" @submit.prevent="submitLeaveForm">
        <header>
          <div>
            <span>请假申请</span>
            <strong>{{ leaveDialog.employeeName || "员工" }}</strong>
          </div>
          <button type="button" class="icon-close-btn" @click="closeLeaveDialog">×</button>
        </header>

        <div class="leave-form-grid">
          <label class="field">
            <span>员工工号</span>
            <input v-model="leaveForm.employeeId" disabled />
          </label>
          <label class="field">
            <span>员工姓名</span>
            <input v-model="leaveDialog.employeeName" disabled />
          </label>
          <label class="field">
            <span>请假类型</span>
            <select v-model="leaveForm.leaveType">
              <option value="ANNUAL">年假</option>
              <option value="SICK">病假</option>
              <option value="PERSONAL">事假</option>
              <option value="MARRIAGE">婚假</option>
              <option value="MATERNITY">产假</option>
            </select>
          </label>
          <label class="field">
            <span>开始日期</span>
            <input v-model="leaveForm.startDate" type="date" />
          </label>
          <label class="field">
            <span>结束日期</span>
            <input v-model="leaveForm.endDate" type="date" />
          </label>
          <label class="field leave-reason-field">
            <span>请假原因</span>
            <textarea v-model.trim="leaveForm.reason" placeholder="例如：个人事务、身体不适、家庭安排"></textarea>
          </label>
          <label v-if="canManageWorkflow" class="auto-approve-field">
            <input v-model="leaveForm.autoApprove" type="checkbox" />
            <span>提交后自动审批通过</span>
          </label>
        </div>

        <p v-if="leaveDialog.message" :class="['workflow-message', leaveDialog.messageType]">
          {{ leaveDialog.message }}
        </p>

        <footer>
          <button type="button" class="secondary-btn" :disabled="leaveDialog.submitting" @click="closeLeaveDialog">
            取消
          </button>
          <button type="submit" class="primary-btn" :disabled="leaveDialog.submitting || !canSubmitLeaveForm">
            {{ leaveDialog.submitting ? "提交中..." : "提交审批" }}
          </button>
        </footer>
      </form>
    </div>
  </div>
</template>

<script setup lang="ts">
import DOMPurify from "dompurify";
import { marked } from "marked";
import { computed, ref, nextTick, onMounted, onUnmounted } from "vue";
import { CAPABILITIES } from "../config/capabilities";
import {
  checkHealth,
  clearAuthToken,
  getAuthToken,
  getCurrentUser,
  getEmployeeOverview,
  getMyEmployeeOverview,
  requestEnterprise,
  requestDigitalTeam,
  getMcpStatus,
  listEmployees,
  login,
  listMcpTools,
  listWorkflowApplications,
  reviewLeaveApplication,
  reviewReimbursementApplication,
  submitLeaveApplication,
  submitServiceTicket,
  getOperationsMetrics,
  createStreamController
} from "../services/enterpriseApi";
import KnowledgeBaseUpload from "../components/KnowledgeBaseUpload.vue";
import type {
  ChatMessage,
  DigitalTeamResponse,
  EmployeeCard,
  EmployeeOverviewResponse,
  McpStatus,
  McpToolCard,
  ReadyCapability,
  TicketResponse,
  UserProfile,
  WorkflowApplication,
  OperationsMetricsResponse
} from "../types/enterprise";

const capabilities = CAPABILITIES;
const readyCapabilities = capabilities.filter((item) => item.status === "ready");
marked.setOptions({
  gfm: true,
  breaks: true
});

const selectedMode = ref<ReadyCapability>("team-chat");
const chatId = ref("default-user");
const inputMessage = ref("");
const isStreaming = ref(false);
const topK = 5;
const healthText = ref("后端状态未检查");
const mcpStatus = ref<McpStatus | null>(null);
const mcpTools = ref<McpToolCard[]>([]);
const currentUser = ref<UserProfile | null>(null);
const isWorkflowMode = ref(false);
const isEmployeeMode = ref(false);
const isMetricsMode = ref(false);
const metrics = ref<OperationsMetricsResponse | null>(null);
const metricsDays = ref(7);
const metricsLoading = ref(false);
const metricsError = ref("");
const loginLoading = ref(false);
const loginError = ref("");
const loginForm = ref({
  username: "zhangsan",
  password: "123456"
});
const messages = ref<ChatMessage[]>([
  {
    id: createClientId(),
    role: "system",
    text: "欢迎使用企业 AI 助手。请选择服务类型后发送问题。"
  }
]);
const workflowTypeFilter = ref<"all" | "leave" | "reimbursement">("all");
const workflowStatusFilter = ref<"all" | "PENDING" | "APPROVED" | "REJECTED">("PENDING");
const workflowApplications = ref<WorkflowApplication[]>([]);
const workflowAllApplications = ref<WorkflowApplication[]>([]);
const selectedWorkflowApplication = ref<WorkflowApplication | null>(null);
const workflowLoading = ref(false);
const workflowMessage = ref("");
const workflowMessageType = ref<"success" | "error" | "idle">("idle");
const employeeDirectory = ref<EmployeeCard[]>([]);
const employeeOverview = ref<EmployeeOverviewResponse | null>(null);
const selectedEmployeeId = ref("");
const employeeSearch = ref("");
const employeeDepartmentFilter = ref("all");
const employeeLoading = ref(false);
const submittingTicketIds = ref<string[]>([]);
const ticketSubmitMessages = ref<Record<string, { type: "success" | "error"; text: string }>>({});

function createClientId(): string {
  if (typeof crypto !== "undefined" && typeof crypto.randomUUID === "function") {
    return crypto.randomUUID();
  }
  return `id-${Date.now()}-${Math.random().toString(16).slice(2)}`;
}
const employeeMessage = ref("");
const reviewDialog = ref<{
  application: WorkflowApplication | null;
  decision: "APPROVED" | "REJECTED";
}>({
  application: null,
  decision: "APPROVED"
});
const reviewComment = ref("");
const reviewSubmitting = ref(false);
const leaveDialog = ref({
  open: false,
  employeeName: "",
  submitting: false,
  message: "",
  messageType: "idle" as "success" | "error" | "idle"
});
const leaveForm = ref({
  employeeId: "",
  leaveType: "ANNUAL" as "ANNUAL" | "SICK" | "PERSONAL" | "MARRIAGE" | "MATERNITY",
  startDate: "",
  endDate: "",
  reason: "",
  autoApprove: false
});
const ticketFormDialog = ref<{
  open: boolean;
  ticket: TicketResponse | null;
  fields: string[];
  values: Record<string, string>;
  message: string;
}>({
  open: false,
  ticket: null,
  fields: [],
  values: {},
  message: ""
});

const messageListRef = ref<HTMLElement | null>(null);
const textareaRef = ref<HTMLTextAreaElement | null>(null);
let currentStreamController: ReturnType<typeof createStreamController> | null = null;

const roleLabelMap: Record<ChatMessage["role"], string> = {
  user: "我",
  assistant: "AI 助手",
  system: "系统"
};

const agentRoster = [
  { code: "knowledge", avatar: "KB", name: "KNOWLEDGE", title: "知识库管理员" },
  { code: "responder", avatar: "RE", name: "RESPONDER", title: "智能响应员" },
  { code: "analyzer", avatar: "AZ", name: "ANALYZER", title: "风险分析官" },
  { code: "router", avatar: "RT", name: "ROUTER", title: "任务路由员" },
  { code: "tracker", avatar: "TK", name: "TRACKER", title: "满意度追踪员" }
] as const;

const currentCapability = computed(() =>
  capabilities.find((item) => item.key === selectedMode.value)
);

const canManageWorkflow = computed(() =>
  currentUser.value?.role === "HR" || currentUser.value?.role === "ADMIN"
);

const canManageKnowledgeBase = computed(() => currentUser.value?.role === "ADMIN");

const employeePrimaryCapabilities = computed(() =>
  readyCapabilities.filter((item) => item.key === "team-chat")
);

const employeeAdvancedCapabilities = computed(() =>
  readyCapabilities.filter((item) => item.key !== "team-chat")
);

const visibleCapabilities = computed(() =>
  canManageWorkflow.value ? readyCapabilities : employeePrimaryCapabilities.value
);

const workspaceTitle = computed(() => {
  if (isWorkflowMode.value) return "审批管理后台";
  if (isEmployeeMode.value) return canManageWorkflow.value ? "员工管理视图" : "我的员工视图";
  return currentCapability.value?.name;
});

const workspaceDescription = computed(() => {
  if (isWorkflowMode.value) return "集中处理请假与报销申请，审批结果实时写入 MySQL 并进入审计日志。";
  if (isEmployeeMode.value) return canManageWorkflow.value
    ? "查看员工档案、假期余额和申请进度，适合 HR/Admin 日常管理。"
    : "查看个人资料、假期余额和业务申请进度。";
  return currentCapability.value?.description;
});

const workspaceModeChip = computed(() => {
  if (isWorkflowMode.value) return "admin";
  if (isEmployeeMode.value) return "employee";
  return selectedMode.value;
});

const workflowStats = computed(() => ({
  pending: workflowAllApplications.value.filter((item) => item.status === "PENDING").length,
  approved: workflowAllApplications.value.filter((item) => item.status === "APPROVED").length,
  rejected: workflowAllApplications.value.filter((item) => item.status === "REJECTED").length,
  total: workflowAllApplications.value.length
}));

const employeeDepartments = computed(() =>
  [...new Set(employeeDirectory.value.map((item) => item.department).filter(Boolean))].sort()
);

const activeTeamResponse = computed<DigitalTeamResponse | null>(() => {
  if (selectedMode.value !== "team-chat") {
    return null;
  }
  const latest = [...messages.value].reverse().find((item) => item.teamResponse);
  return latest?.teamResponse ?? null;
});

const activeAgentCodes = computed(() => {
  if (activeTeamResponse.value) {
    return activeTeamResponse.value.steps.map((item) => item.code);
  }
  if (selectedMode.value === "team-chat") {
    return agentRoster.map((item) => item.code);
  }
  if (selectedMode.value === "tool-chat") {
    return ["responder", "router"];
  }
  if (selectedMode.value === "mcp") {
    return ["knowledge", "responder", "router"];
  }
  if (selectedMode.value === "rag-chat") {
    return ["knowledge", "responder"];
  }
  if (selectedMode.value === "ticket") {
    return ["router", "tracker"];
  }
  return ["responder"];
});

const healthStatusClass = computed(() => {
  if (healthText.value.includes("在线")) {
    return "online";
  }
  if (healthText.value.includes("不可用")) {
    return "offline";
  }
  return "idle";
});

const employeeQuickPromptsMap: Record<ReadyCapability, string[]> = {
  "team-chat": [
    "我明天请 1 天年假",
    "查一下我的假期余额",
    "我想申请交通费报销 80 元"
  ],
  chat: [
    "请介绍一下你能帮我办理哪些员工服务",
    "我想申请年假，流程是什么？",
    "报销打车费需要准备什么材料？"
  ],
  "rag-chat": [
    "请按公司制度说明请假审批流程",
    "差旅报销金额上限是多少？",
    "报销单据最晚什么时候提交？"
  ],
  ticket: [
    "帮我整理一个请假申请工单",
    "帮我整理一个报销异常工单",
    "帮我生成一个办公用品申领工单"
  ],
  "tool-chat": [
    "查一下我的假期余额",
    "帮我查我的基本信息",
    "今天星期几？到月底还有多少个工作日"
  ],
  mcp: [
    "列出当前 MCP Server 上可用的工具",
    "通过 MCP 查询我的假期余额",
    "通过 MCP 帮我看今天到月底的工作日"
  ]
};

const managerQuickPromptsMap: Record<ReadyCapability, string[]> = {
  "team-chat": [
    "张三想申请年假，帮我判断余额、流程和下一步动作",
    "报销处理超时，帮我分析风险并生成跟进建议",
    "请按公司制度说明差旅报销流程，并判断是否需要转人工"
  ],
  chat: [
    "请介绍一下你能提供哪些 HR/Admin 支持",
    "员工申请年假，HR 审批时要看哪些信息？",
    "报销打车费需要准备什么材料？"
  ],
  "rag-chat": [
    "请按公司制度说明请假审批流程",
    "差旅报销金额上限是多少？",
    "报销单据最晚什么时候提交？"
  ],
  ticket: [
    "帮我生成一个员工请假处理工单",
    "帮我创建报销异常处理工单",
    "帮我整理办公用品申领工单"
  ],
  "tool-chat": [
    "帮我查询张三的假期余额",
    "帮我查询员工 E001 的基本信息",
    "帮员工 E001 申请 3 天年假，开始日期 2026-05-01"
  ],
  mcp: [
    "列出当前 MCP Server 上可用的工具",
    "通过 MCP 查询员工 E001 的基本信息",
    "通过 MCP 帮员工 E001 查询假期余额"
  ]
};

const quickPrompts = computed(() =>
  (canManageWorkflow.value ? managerQuickPromptsMap : employeeQuickPromptsMap)[selectedMode.value]
);

const canSubmitLeaveForm = computed(() =>
  Boolean(
    leaveForm.value.employeeId
      && leaveForm.value.leaveType
      && leaveForm.value.startDate
      && leaveForm.value.endDate
      && leaveForm.value.reason
      && leaveForm.value.startDate <= leaveForm.value.endDate
  )
);

const canSubmitTicketForm = computed(() =>
  ticketFormDialog.value.fields.length > 0
    && ticketFormDialog.value.fields.every((field) => Boolean(ticketFormDialog.value.values[field]?.trim()))
);

function appendMessage(message: Omit<ChatMessage, "id">): void {
  messages.value.push({
    id: createClientId(),
    ...message
  });
}

function onUsePrompt(prompt: string): void {
  inputMessage.value = prompt;
  textareaRef.value?.focus();
}

function handleTicketFollowup(ticket: TicketResponse): void {
  openTicketFollowupForm(ticket);
}

function openTicketFollowupForm(ticket: TicketResponse): void {
  const fields = ticket.missingFields.length > 0 ? ticket.missingFields : ticket.requiredFields;
  const values = fields.reduce<Record<string, string>>((accumulator, field) => {
    accumulator[field] = getTicketFieldInitialValue(ticket, field);
    return accumulator;
  }, {});

  ticketFormDialog.value = {
    open: true,
    ticket,
    fields,
    values,
    message: ""
  };

  nextTick(() => {
    const firstField = document.querySelector<HTMLInputElement | HTMLTextAreaElement>(
      ".ticket-form-dialog input:not([disabled]), .ticket-form-dialog textarea:not([disabled])"
    );
    firstField?.focus();
  });
}

function closeTicketFormDialog(): void {
  if (isStreaming.value) {
    return;
  }
  ticketFormDialog.value = {
    open: false,
    ticket: null,
    fields: [],
    values: {},
    message: ""
  };
}

async function submitTicketForm(): Promise<void> {
  const dialog = ticketFormDialog.value;
  const ticket = dialog.ticket;
  if (!ticket || isStreaming.value) {
    return;
  }

  const missingField = dialog.fields.find((field) => !dialog.values[field]?.trim());
  if (missingField) {
    dialog.message = `请补充${missingField}。`;
    return;
  }

  const supplement = dialog.fields
    .map((field) => `${field}：${dialog.values[field].trim()}`)
    .join("；");
  ticketFormDialog.value = {
    open: false,
    ticket: null,
    fields: [],
    values: {},
    message: ""
  };
  isEmployeeMode.value = false;
  isWorkflowMode.value = false;
  selectedMode.value = "ticket";
  inputMessage.value = `补充工单 ${ticket.ticketId}：${supplement}`;
  await nextTick();
  onSend();
}

function getTicketFieldInitialValue(ticket: TicketResponse, field: string): string {
  const normalizedField = field.replace(/\s/g, "");
  const employee = employeeOverview.value?.employee;

  if (normalizedField.includes("申请人姓名") || normalizedField.includes("员工姓名")) {
    return ticket.employeeName || employee?.name || currentUser.value?.displayName || "";
  }
  if (
    normalizedField.includes("员工工号")
    || normalizedField.includes("员工编号")
    || normalizedField.includes("申请人工号")
  ) {
    return ticket.employeeId || employee?.employeeId || currentUser.value?.employeeId || "";
  }
  if (normalizedField.includes("所属部门") || normalizedField.includes("部门")) {
    return isUsableTicketValue(ticket.department) ? ticket.department : employee?.department || "";
  }

  return "";
}

function isUsableTicketValue(value: string | null | undefined): value is string {
  if (!value) {
    return false;
  }
  return !["待确认", "待补充", "未知", "未提供"].some((keyword) => value.includes(keyword));
}

function isLongTicketField(field: string): boolean {
  return /(说明|原因|描述|用途|备注|详情|需求)/.test(field);
}

function ticketFieldInputType(field: string): "date" | "text" {
  return /(日期|时间)/.test(field) ? "date" : "text";
}

function ticketFieldPlaceholder(field: string): string {
  if (/姓名/.test(field)) return "例如：张三";
  if (/部门/.test(field)) return "例如：行政服务部";
  if (/数量/.test(field)) return "例如：A4 纸 2 包、签字笔 10 支";
  if (/物品|用品|名称/.test(field)) return "例如：A4 纸、签字笔";
  if (/用途|说明|原因|描述/.test(field)) return "请输入具体用途或背景说明";
  return `请输入${field}`;
}

function startEmployeeOaChat(type: "leave" | "reimbursement" | "policy"): void {
  if (type === "leave") {
    openLeaveDialog();
    return;
  }
  isEmployeeMode.value = false;
  isWorkflowMode.value = false;
  selectedMode.value = type === "policy" ? "rag-chat" : "team-chat";
  const promptMap = {
    leave: "我明天请 1 天年假",
    reimbursement: "我想申请交通费报销 80 元",
    policy: "请按公司制度说明请假审批流程"
  } as const;
  onUsePrompt(promptMap[type]);
}

function fillDemoUser(username: string): void {
  loginForm.value.username = username;
  loginForm.value.password = "123456";
}

async function onLogin(): Promise<void> {
  loginLoading.value = true;
  loginError.value = "";
  try {
    const result = await login(loginForm.value.username, loginForm.value.password);
    currentUser.value = result.user;
    chatId.value = result.user.username;
    messages.value = [
      {
        id: createClientId(),
        role: "system",
        text: `欢迎回来，${result.user.displayName}。企业 AI 助手已连接你的账号权限。`
      }
    ];
    await onHealthCheck();
  } catch (error) {
    loginError.value = extractErrorMessage(error);
  } finally {
    loginLoading.value = false;
  }
}

function onLogout(): void {
  clearAuthToken();
  currentUser.value = null;
  isWorkflowMode.value = false;
  isEmployeeMode.value = false;
  isMetricsMode.value = false;
  metrics.value = null;
  chatId.value = "default-user";
  mcpStatus.value = null;
  mcpTools.value = [];
  workflowApplications.value = [];
  workflowAllApplications.value = [];
  selectedWorkflowApplication.value = null;
  employeeDirectory.value = [];
  employeeOverview.value = null;
  selectedEmployeeId.value = "";
}

function onSelectMode(mode: ReadyCapability): void {
  isWorkflowMode.value = false;
  isEmployeeMode.value = false;
  isMetricsMode.value = false;
  selectedMode.value = mode;
  if (mode === "mcp") {
    refreshMcpInfo();
  }
}

async function onSelectWorkflow(): Promise<void> {
  isWorkflowMode.value = true;
  isEmployeeMode.value = false;
  isMetricsMode.value = false;
  await loadWorkflowApplications();
}

async function onSelectMetrics(): Promise<void> {
  if (!canManageWorkflow.value) return;
  isWorkflowMode.value = false;
  isEmployeeMode.value = false;
  isMetricsMode.value = true;
  await refreshMetrics();
}

async function onSelectEmployeeView(): Promise<void> {
  isWorkflowMode.value = false;
  isEmployeeMode.value = true;
  isMetricsMode.value = false;
  await refreshEmployeeView();
}

async function refreshMetrics(): Promise<void> {
  if (!canManageWorkflow.value) return;
  metricsLoading.value = true;
  metricsError.value = "";
  try {
    metrics.value = await getOperationsMetrics(metricsDays.value);
  } catch (error) {
    metricsError.value = `指标加载失败：${extractErrorMessage(error)}`;
  } finally {
    metricsLoading.value = false;
  }
}

function formatPercent(successful: number, total: number): string {
  return total ? `${Math.round((successful / total) * 100)}%` : "0%";
}

function toolBarWidth(total: number): number {
  const max = Math.max(...(metrics.value?.topTools || []).map((item) => item.total), 1);
  return Math.max(6, Math.round((total / max) * 100));
}

async function loadWorkflowApplications(clearMessage: boolean = true): Promise<void> {
  if (!canManageWorkflow.value) {
    return;
  }
  workflowLoading.value = true;
  if (clearMessage) {
    workflowMessage.value = "";
    workflowMessageType.value = "idle";
  }
  try {
    const [result, allResult] = await Promise.all([
      listWorkflowApplications(workflowTypeFilter.value, workflowStatusFilter.value),
      listWorkflowApplications("all", "all")
    ]);
    workflowApplications.value = result.applications;
    workflowAllApplications.value = allResult.applications;
    if (!selectedWorkflowApplication.value && result.applications.length > 0) {
      selectedWorkflowApplication.value = result.applications[0];
    }
    if (selectedWorkflowApplication.value) {
      selectedWorkflowApplication.value = allResult.applications.find((item) =>
        item.applicationId === selectedWorkflowApplication.value?.applicationId
        && item.type === selectedWorkflowApplication.value?.type
      ) ?? result.applications[0] ?? null;
    }
  } catch (error) {
    workflowMessage.value = `审批列表加载失败：${extractErrorMessage(error)}`;
    workflowMessageType.value = "error";
  } finally {
    workflowLoading.value = false;
  }
}

async function refreshWorkflowApplications(): Promise<void> {
  await loadWorkflowApplications();
}

async function refreshEmployeeDirectory(): Promise<void> {
  if (!canManageWorkflow.value) {
    return;
  }
  employeeLoading.value = true;
  employeeMessage.value = "";
  try {
    const result = await listEmployees(employeeSearch.value, employeeDepartmentFilter.value);
    employeeDirectory.value = result.employees;
    if (!selectedEmployeeId.value && result.employees.length > 0) {
      selectedEmployeeId.value = currentUser.value?.employeeId || result.employees[0].employeeId;
    }
    if (selectedEmployeeId.value) {
      await loadEmployeeOverview(selectedEmployeeId.value);
    }
  } catch (error) {
    employeeMessage.value = `员工列表加载失败：${extractErrorMessage(error)}`;
  } finally {
    employeeLoading.value = false;
  }
}

async function refreshEmployeeView(): Promise<void> {
  employeeLoading.value = true;
  employeeMessage.value = "";
  try {
    if (canManageWorkflow.value) {
      const result = await listEmployees(employeeSearch.value, employeeDepartmentFilter.value);
      employeeDirectory.value = result.employees;
      if (!selectedEmployeeId.value) {
        selectedEmployeeId.value = currentUser.value?.employeeId || result.employees[0]?.employeeId || "";
      }
      if (selectedEmployeeId.value) {
        employeeOverview.value = await getEmployeeOverview(selectedEmployeeId.value);
      } else {
        employeeOverview.value = null;
      }
      return;
    }
    employeeOverview.value = await getMyEmployeeOverview();
    selectedEmployeeId.value = employeeOverview.value.employee?.employeeId || "";
  } catch (error) {
    employeeMessage.value = `员工视图加载失败：${extractErrorMessage(error)}`;
  } finally {
    employeeLoading.value = false;
  }
}

async function loadEmployeeOverview(employeeId: string): Promise<void> {
  try {
    selectedEmployeeId.value = employeeId;
    employeeOverview.value = await getEmployeeOverview(employeeId);
  } catch (error) {
    employeeMessage.value = `员工详情加载失败：${extractErrorMessage(error)}`;
  }
}

async function selectEmployee(employeeId: string): Promise<void> {
  employeeLoading.value = true;
  employeeMessage.value = "";
  await loadEmployeeOverview(employeeId);
  employeeLoading.value = false;
}

function openLeaveDialog(): void {
  const employee = employeeOverview.value?.employee;
  const fallbackEmployeeId = currentUser.value?.employeeId || selectedEmployeeId.value || "";
  const fallbackName = currentUser.value?.displayName || "";
  leaveForm.value = {
    employeeId: employee?.employeeId || fallbackEmployeeId,
    leaveType: "ANNUAL",
    startDate: "",
    endDate: "",
    reason: "",
    autoApprove: false
  };
  leaveDialog.value = {
    open: true,
    employeeName: employee?.name || fallbackName,
    submitting: false,
    message: "",
    messageType: "idle"
  };
}

function closeLeaveDialog(): void {
  if (leaveDialog.value.submitting) {
    return;
  }
  leaveDialog.value.open = false;
  leaveDialog.value.message = "";
}

async function submitLeaveForm(): Promise<void> {
  if (!canSubmitLeaveForm.value) {
    leaveDialog.value.message = leaveForm.value.startDate > leaveForm.value.endDate
      ? "结束日期不能早于开始日期。"
      : "请完整填写请假类型、日期和原因。";
    leaveDialog.value.messageType = "error";
    return;
  }

  leaveDialog.value.submitting = true;
  leaveDialog.value.message = "";
  leaveDialog.value.messageType = "idle";
  try {
    const result = await submitLeaveApplication({ ...leaveForm.value });
    if (!result.success) {
      leaveDialog.value.message = result.message;
      leaveDialog.value.messageType = "error";
      return;
    }
    leaveDialog.value.message = result.message;
    leaveDialog.value.messageType = "success";
    await refreshEmployeeView();
    if (canManageWorkflow.value) {
      await loadWorkflowApplications(false);
    }
    setTimeout(() => {
      if (!leaveDialog.value.submitting) {
        leaveDialog.value.open = false;
      }
    }, 650);
  } catch (error) {
    leaveDialog.value.message = `请假提交失败：${extractErrorMessage(error)}`;
    leaveDialog.value.messageType = "error";
  } finally {
    leaveDialog.value.submitting = false;
  }
}

function openReviewDialog(application: WorkflowApplication, decision: "APPROVED" | "REJECTED"): void {
  reviewDialog.value = { application, decision };
  reviewComment.value = decision === "APPROVED" ? "审批通过" : "";
}

function closeReviewDialog(): void {
  if (reviewSubmitting.value) {
    return;
  }
  reviewDialog.value = { application: null, decision: "APPROVED" };
  reviewComment.value = "";
}

async function submitReview(): Promise<void> {
  const application = reviewDialog.value.application;
  if (!application || !reviewComment.value) {
    return;
  }
  reviewSubmitting.value = true;
  workflowMessage.value = "";
  workflowMessageType.value = "idle";
  try {
    const request = {
      decision: reviewDialog.value.decision,
      comment: reviewComment.value
    };
    const result = application.type === "leave"
      ? await reviewLeaveApplication(application.applicationId, request)
      : await reviewReimbursementApplication(application.applicationId, request);
    workflowMessage.value = result.message;
    workflowMessageType.value = "success";
    reviewDialog.value = { application: null, decision: "APPROVED" };
    reviewComment.value = "";
    await loadWorkflowApplications(false);
  } catch (error) {
    workflowMessage.value = `审批提交失败：${extractErrorMessage(error)}`;
    workflowMessageType.value = "error";
  } finally {
    reviewSubmitting.value = false;
  }
}

function workflowTypeLabel(type: string): string {
  return type === "leave" ? "请假" : "报销";
}

function statusLabel(status: string): string {
  if (status === "PENDING") return "待审批";
  if (status === "APPROVED") return "已通过";
  if (status === "REJECTED") return "已驳回";
  return status;
}

function ticketStatusLabel(status: string): string {
  if (status === "NEED_MORE_INFO") return "待补充信息";
  if (status === "READY_TO_SUBMIT") return "可提交服务台";
  if (status === "SUBMITTED") return "已提交服务台";
  return status;
}

function ticketSummaryText(ticket: TicketResponse): string {
  if (ticket.status === "SUBMITTED") {
    return `工单已提交至${ticket.assigneeGroup}，等待受理。`;
  }
  return ticket.missingFields.length > 0
    ? "工单草稿已生成，补齐信息后即可转交服务台。"
    : "信息已基本齐全，可转交服务台处理。";
}

function isTicketSubmitting(ticketId: string): boolean {
  return submittingTicketIds.value.includes(ticketId);
}

async function submitTicket(ticket: TicketResponse): Promise<void> {
  if (ticket.missingFields.length > 0 || ticket.status !== "READY_TO_SUBMIT" || isTicketSubmitting(ticket.ticketId)) {
    return;
  }
  submittingTicketIds.value = [...submittingTicketIds.value, ticket.ticketId];
  const nextSubmitMessages = { ...ticketSubmitMessages.value };
  delete nextSubmitMessages[ticket.ticketId];
  ticketSubmitMessages.value = nextSubmitMessages;
  try {
    const result = await submitServiceTicket(ticket);
    updateTicketMessage(ticket.ticketId, result.ticket);
    ticketSubmitMessages.value = {
      ...ticketSubmitMessages.value,
      [ticket.ticketId]: { type: "success", text: result.message }
    };
  } catch (error) {
    ticketSubmitMessages.value = {
      ...ticketSubmitMessages.value,
      [ticket.ticketId]: { type: "error", text: `提交失败：${extractErrorMessage(error)}` }
    };
  } finally {
    submittingTicketIds.value = submittingTicketIds.value.filter((id) => id !== ticket.ticketId);
  }
}

function updateTicketMessage(ticketId: string, updatedTicket: TicketResponse): void {
  const message = [...messages.value].reverse().find((item) => item.ticket?.ticketId === ticketId);
  if (message) {
    message.ticket = updatedTicket;
    message.text = updatedTicket.description;
  }
}

function applicationSummary(application: WorkflowApplication): string {
  if (application.type === "leave") {
    return `${application.applicationType} · ${application.startDate} 至 ${application.endDate} · ${application.days ?? 0} 天`;
  }
  return `${application.applicationType} · ${Number(application.amount ?? 0).toFixed(2)} 元`;
}

async function refreshMcpInfo(): Promise<void> {
  try {
    const [status, tools] = await Promise.all([getMcpStatus(), listMcpTools()]);
    mcpStatus.value = status;
    mcpTools.value = tools;
  } catch (error) {
    appendMessage({
      role: "assistant",
      text: `MCP 信息加载失败：${extractErrorMessage(error)}`
    });
  }
}

function renderAssistantMarkdown(markdown: string): string {
  if (!markdown) return "";
  const rendered = marked.parse(markdown) as string;
  return DOMPurify.sanitize(rendered);
}

function splitReferenceSection(text: string): { answer: string; reference: string } {
  const referenceMarker = "【参考来源】";
  const markerIndex = text.lastIndexOf(referenceMarker);
  if (markerIndex === -1) {
    return { answer: text, reference: "" };
  }
  if (markerIndex === 0) {
    return splitLeadingReferenceSection(text, referenceMarker);
  }

  const beforeMarker = text.slice(0, markerIndex);
  const separatorIndex = beforeMarker.lastIndexOf("---");
  const answer = separatorIndex >= 0
    ? beforeMarker.slice(0, separatorIndex).trim()
    : beforeMarker.trim();

  if (!answer) {
    return { answer: text, reference: "" };
  }

  return {
    answer,
    reference: text.slice(markerIndex).trim()
  };
}

function splitLeadingReferenceSection(text: string, referenceMarker: string): { answer: string; reference: string } {
  const lines = text.split(/\r?\n/);
  let answerStartIndex = -1;
  let hasReferenceItem = false;

  for (let index = 1; index < lines.length; index += 1) {
    const line = lines[index].trim();
    if (!line) {
      continue;
    }
    if (isReferenceLine(line)) {
      hasReferenceItem = true;
      continue;
    }
    if (hasReferenceItem) {
      answerStartIndex = index;
      break;
    }
  }

  if (answerStartIndex === -1) {
    return { answer: "", reference: text.trim() };
  }

  const reference = lines.slice(0, answerStartIndex).join("\n").trim();
  const answer = lines.slice(answerStartIndex).join("\n").trim();
  return {
    answer,
    reference: reference || referenceMarker
  };
}

function isReferenceLine(line: string): boolean {
  return /^\[\d+\]\s+/.test(line)
    || /^\d+\.\s+\[/.test(line)
    || /^[-*]\s+/.test(line);
}

function getAnswerText(text: string): string {
  return splitReferenceSection(text).answer;
}

function getReferenceText(text: string): string {
  return splitReferenceSection(text).reference;
}

async function onHealthCheck(): Promise<void> {
  try {
    healthText.value = "检测中...";
    const result = await checkHealth();
    healthText.value = `后端在线：${result.trim() || "OK"}`;
  } catch (error) {
    healthText.value = `后端不可用：${extractErrorMessage(error)}`;
  }
}

function onSend(): void {
  if (!inputMessage.value || isStreaming.value) {
    return;
  }

  const currentInput = inputMessage.value;
  inputMessage.value = "";
  appendMessage({ role: "user", text: currentInput });

  if (selectedMode.value === "ticket"
      || selectedMode.value === "team-chat"
      || selectedMode.value === "tool-chat"
      || selectedMode.value === "mcp") {
    handleNonStreamRequest(currentInput);
    return;
  }

  handleStreamRequest(currentInput);
}

async function handleNonStreamRequest(currentInput: string): Promise<void> {
  isStreaming.value = true;
  try {
    if (selectedMode.value === "team-chat") {
      const teamResponse = await requestDigitalTeam(
        currentInput,
        chatId.value || "default-user",
        topK
      );
      appendMessage({
        role: "assistant",
        text: teamResponse.answer,
        teamResponse
      });
      await nextTick();
      scrollToBottom();
      return;
    }

    const responseText = await requestEnterprise(
      selectedMode.value,
      currentInput,
      chatId.value || "default-user"
    );
    appendMessage({
      role: "assistant",
      text: typeof responseText === "string" ? responseText : responseText.description,
      ticket: selectedMode.value === "ticket" && typeof responseText !== "string"
        ? responseText as TicketResponse
        : undefined,
      isJson: false
    });
    await nextTick();
    scrollToBottom();
  } catch (error) {
    appendMessage({
      role: "assistant",
      text: `调用失败：${extractErrorMessage(error)}`
    });
  } finally {
    isStreaming.value = false;
  }
}

function handleStreamRequest(currentInput: string): void {
  const assistantMessageId = createClientId();
  const assistantMessage: ChatMessage = {
    id: assistantMessageId,
    role: "assistant",
    text: "",
    streaming: true
  };
  messages.value.push(assistantMessage);

  isStreaming.value = true;

  if (currentStreamController) {
    currentStreamController.close();
  }
  currentStreamController = createStreamController();

  currentStreamController.stream(
    selectedMode.value,
    currentInput,
    chatId.value || "default-user",
    {
      onChunk: (chunk: string) => {
        const msg = messages.value.find((m) => m.id === assistantMessageId);
        if (msg) {
          msg.text += chunk;
          nextTick(() => {
            scrollToBottom();
          });
        }
      },
      onDone: (fullContent: string) => {
        const msg = messages.value.find((m) => m.id === assistantMessageId);
        if (msg) {
          msg.text = fullContent;
          msg.streaming = false;
        }
        isStreaming.value = false;
        nextTick(() => {
          scrollToBottom();
        });
      },
      onError: (error: Error) => {
        const msg = messages.value.find((m) => m.id === assistantMessageId);
        if (msg) {
          msg.text = `流式请求失败：${error.message}`;
          msg.streaming = false;
        }
        isStreaming.value = false;
      }
    },
      topK
  );
}

function scrollToBottom(): void {
  const messageList = messageListRef.value;
  if (messageList) {
    messageList.scrollTop = messageList.scrollHeight;
  }
}

function extractErrorMessage(error: unknown): string {
  if (typeof error === "object" && error !== null && "response" in error) {
    const response = (error as { response?: { data?: { message?: string } } }).response;
    if (response?.data?.message) {
      return response.data.message;
    }
  }
  if (error instanceof Error) {
    return error.message;
  }
  return "未知错误";
}

onMounted(async () => {
  if (!getAuthToken()) {
    return;
  }
  try {
    currentUser.value = await getCurrentUser();
    chatId.value = currentUser.value.username;
    await onHealthCheck();
    if (isWorkflowMode.value && canManageWorkflow.value) {
      await loadWorkflowApplications();
    }
  } catch {
    clearAuthToken();
    currentUser.value = null;
  }
});

onUnmounted(() => {
  if (currentStreamController) {
    currentStreamController.close();
  }
});
</script>

<style scoped>
.auth-page {
  grid-template-columns: minmax(320px, 460px);
  align-items: center;
  justify-content: center;
}

.login-panel {
  z-index: 1;
  padding: 28px;
}

.login-brand {
  margin-bottom: 22px;
}

.login-form {
  display: grid;
  gap: 14px;
}

.login-form .primary-btn {
  width: 100%;
}

.login-error {
  margin: 0;
  color: #f87171;
  font-size: 13px;
  line-height: 1.5;
}

.demo-users {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  align-items: center;
  margin-top: 18px;
  padding-top: 18px;
  border-top: 1px solid rgba(148, 163, 184, 0.14);
}

.demo-users span {
  color: #64748b;
  font-size: 12px;
}

.demo-users button {
  border: 1px solid rgba(148, 163, 184, 0.18);
  border-radius: 999px;
  padding: 7px 10px;
  color: #cbd5e1;
  background: rgba(30, 41, 59, 0.52);
  font-size: 12px;
}

.demo-users button:hover {
  border-color: rgba(96, 165, 250, 0.45);
  color: #f8fafc;
}

.user-card {
  display: grid;
  gap: 12px;
}

.primary-service-card h2,
.advanced-service-card summary {
  color: #f8fafc;
}

.advanced-service-card {
  padding: 0;
  overflow: hidden;
}

.advanced-service-card summary {
  padding: 14px 16px;
  cursor: pointer;
  font-size: 13px;
  font-weight: 700;
  list-style: none;
}

.advanced-service-card summary::-webkit-details-marker {
  display: none;
}

.advanced-service-card .mode-grid {
  padding: 0 16px 16px;
}

.user-profile {
  display: flex;
  align-items: center;
  gap: 10px;
}

.user-profile span {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 36px;
  height: 36px;
  border-radius: 10px;
  color: #ffffff;
  background: linear-gradient(135deg, #2563eb, #10b981);
  font-weight: 700;
}

.user-profile strong {
  display: block;
  color: #f8fafc;
  font-size: 14px;
}

.user-profile p {
  margin: 3px 0 0;
  color: #64748b;
  font-size: 12px;
}

.logout-btn {
  width: 100%;
}

.team-cockpit {
  display: grid;
  gap: 12px;
  padding: 14px 20px;
  border-bottom: 1px solid rgba(148, 163, 184, 0.12);
  background: rgba(15, 23, 42, 0.28);
}

.agent-roster {
  display: grid;
  grid-template-columns: repeat(5, minmax(0, 1fr));
  gap: 8px;
}

.agent-tile {
  display: flex;
  align-items: center;
  gap: 10px;
  min-width: 0;
  border: 1px solid rgba(148, 163, 184, 0.14);
  border-radius: 12px;
  padding: 10px;
  background: rgba(30, 41, 59, 0.42);
  opacity: 0.72;
}

.agent-tile.active {
  opacity: 1;
  border-color: rgba(96, 165, 250, 0.42);
  background: rgba(37, 99, 235, 0.12);
}

.agent-avatar {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 34px;
  height: 34px;
  flex: 0 0 34px;
  border-radius: 10px;
  color: #ffffff;
  font-size: 11px;
  font-weight: 800;
}

.agent-tile.knowledge .agent-avatar { background: #2563eb; }
.agent-tile.responder .agent-avatar { background: #7c3aed; }
.agent-tile.analyzer .agent-avatar { background: #db2777; }
.agent-tile.router .agent-avatar { background: #059669; }
.agent-tile.tracker .agent-avatar { background: #d97706; }

.agent-tile strong {
  display: block;
  overflow: hidden;
  color: #f8fafc;
  font-size: 12px;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.agent-tile p {
  margin: 2px 0 0;
  overflow: hidden;
  color: #64748b;
  font-size: 11px;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.route-strip,
.mcp-strip {
  display: grid;
  gap: 8px;
}

.route-strip {
  grid-template-columns: repeat(4, minmax(0, 1fr));
}

.mcp-strip {
  grid-template-columns: repeat(2, minmax(0, 1fr)) auto;
  align-items: stretch;
}

.route-strip div,
.mcp-strip div {
  border-radius: 10px;
  padding: 9px 10px;
  background: rgba(15, 23, 42, 0.58);
  border: 1px solid rgba(148, 163, 184, 0.12);
}

.route-strip span,
.mcp-strip span {
  display: block;
  color: #64748b;
  font-size: 10px;
  font-weight: 700;
  letter-spacing: 0.08em;
}

.route-strip strong,
.mcp-strip strong {
  display: block;
  margin-top: 4px;
  overflow: hidden;
  color: #e2e8f0;
  font-size: 12px;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.risk-text.low { color: #34d399; }
.risk-text.medium { color: #fbbf24; }
.risk-text.high { color: #f87171; }

.workflow-panel {
  grid-row: 2 / -1;
  display: grid;
  grid-template-rows: auto 1fr;
  gap: 12px;
  min-height: 0;
  padding: 18px 20px;
  overflow: hidden;
}

.admin-kpis {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 10px;
}

.admin-kpis article,
.leave-balance-grid article {
  border: 1px solid rgba(148, 163, 184, 0.14);
  border-radius: 14px;
  padding: 14px;
  background: rgba(15, 23, 42, 0.52);
}

.admin-kpis span,
.leave-balance-grid span {
  display: block;
  color: #64748b;
  font-size: 11px;
  font-weight: 800;
}

.admin-kpis strong,
.leave-balance-grid strong {
  display: block;
  margin-top: 8px;
  color: #f8fafc;
  font-size: 24px;
}

.admin-console {
  display: grid;
  grid-template-columns: minmax(620px, 1fr) minmax(280px, 320px);
  gap: 12px;
  min-height: 0;
}

.admin-list-panel,
.admin-detail-panel,
.employee-directory,
.employee-overview {
  min-height: 0;
  border: 1px solid rgba(148, 163, 184, 0.14);
  border-radius: 16px;
  background: rgba(15, 23, 42, 0.46);
}

.admin-list-panel {
  display: grid;
  grid-template-rows: auto auto 1fr;
  gap: 12px;
  min-width: 0;
  padding: 14px;
}

.admin-detail-panel {
  overflow: auto;
  padding: 14px;
}

.console-section-title {
  display: grid;
  gap: 3px;
  margin-bottom: 12px;
}

.console-section-title span {
  color: #60a5fa;
  font-size: 10px;
  font-weight: 900;
  letter-spacing: 0.1em;
}

.console-section-title strong {
  color: #f8fafc;
  font-size: 15px;
}

.detail-row {
  display: grid;
  gap: 6px;
  padding: 12px 0;
  border-bottom: 1px solid rgba(148, 163, 184, 0.1);
}

.detail-row span {
  color: #64748b;
  font-size: 11px;
  font-weight: 800;
}

.detail-row strong,
.detail-row p {
  margin: 0;
  color: #e2e8f0;
  font-size: 13px;
  line-height: 1.6;
}

.employee-panel {
  grid-row: 2 / -1;
  display: grid;
  grid-template-columns: minmax(260px, 320px) minmax(0, 1fr);
  gap: 16px;
  min-height: 0;
  padding: 16px 20px 20px;
  overflow: auto;
  background: transparent;
}

.employee-panel.self-service-panel {
  grid-template-columns: 1fr;
}

.employee-directory {
  display: grid;
  grid-template-rows: auto auto 1fr;
  padding: 14px;
}

.directory-search {
  display: grid;
  grid-template-columns: 1fr;
  gap: 8px;
  margin-bottom: 12px;
}

.directory-search select,
.workflow-filters select {
  border: 1px solid rgba(148, 163, 184, 0.2);
  border-radius: 10px;
  padding: 9px 10px;
  color: #e2e8f0;
  background: rgba(15, 23, 42, 0.72);
  outline: none;
}

.directory-list,
.application-list {
  display: grid;
  align-content: start;
  gap: 8px;
  min-height: 0;
  overflow: auto;
}

.directory-item {
  display: flex;
  align-items: center;
  gap: 10px;
  width: 100%;
  border: 1px solid rgba(148, 163, 184, 0.12);
  border-radius: 12px;
  padding: 10px;
  text-align: left;
  background: rgba(30, 41, 59, 0.38);
}

.directory-item.active {
  border-color: rgba(96, 165, 250, 0.48);
  background: rgba(37, 99, 235, 0.16);
}

.directory-item > span,
.employee-avatar-lg {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  color: #ffffff;
  background: linear-gradient(135deg, #2563eb, #059669);
  font-weight: 800;
}

.directory-item > span {
  width: 34px;
  height: 34px;
  flex: 0 0 34px;
  border-radius: 10px;
}

.directory-item strong,
.application-card strong {
  display: block;
  color: #f8fafc;
  font-size: 13px;
}

.directory-item p,
.application-card p,
.application-card footer {
  margin: 4px 0 0;
  color: #94a3b8;
  font-size: 12px;
  line-height: 1.5;
}

.employee-overview {
  display: grid;
  grid-template-rows: auto auto auto auto minmax(0, 1fr);
  gap: 14px;
  padding: 18px;
  overflow: auto;
  border-color: rgba(148, 163, 184, 0.14);
  background: rgba(15, 23, 42, 0.46);
  box-shadow: none;
}

.employee-toolbar {
  display: flex;
  justify-content: space-between;
  gap: 12px;
  align-items: center;
}

.employee-toolbar span {
  color: #60a5fa;
  font-size: 10px;
  font-weight: 900;
  letter-spacing: 0.1em;
}

.employee-toolbar h3,
.employee-profile-card h3 {
  margin: 3px 0 0;
  color: #f8fafc;
}

.employee-dashboard {
  display: grid;
  grid-template-columns: minmax(0, 1fr) minmax(180px, 240px);
  gap: 12px;
}

.employee-profile-card {
  display: grid;
  grid-template-columns: auto minmax(0, 1fr);
  gap: 16px;
  align-items: center;
  border: 1px solid rgba(148, 163, 184, 0.12);
  border-radius: 14px;
  padding: 16px;
  background:
    linear-gradient(135deg, rgba(37, 99, 235, 0.16), rgba(8, 47, 73, 0.12)),
    rgba(15, 23, 42, 0.5);
}

.employee-profile-label,
.employee-summary-card span,
.leave-balance-grid em {
  display: block;
  color: #64748b;
  font-size: 11px;
  font-weight: 800;
}

.employee-avatar-lg {
  width: 58px;
  height: 58px;
  flex: 0 0 58px;
  border-radius: 16px;
  font-size: 22px;
}

.employee-profile-card p {
  margin: 5px 0 0;
  color: #94a3b8;
  font-size: 13px;
  line-height: 1.5;
}

.employee-contact {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  margin-top: 10px;
}

.employee-contact span {
  border-radius: 999px;
  padding: 5px 9px;
  color: #cbd5e1;
  background: rgba(15, 23, 42, 0.54);
  font-size: 11px;
}

.employee-summary-card {
  display: grid;
  align-content: center;
  border: 1px solid rgba(96, 165, 250, 0.22);
  border-radius: 14px;
  padding: 16px;
  background: rgba(37, 99, 235, 0.12);
}

.employee-summary-card strong {
  margin-top: 6px;
  color: #93c5fd;
  font-size: 32px;
  line-height: 1;
}

.employee-summary-card p {
  margin: 8px 0 0;
  color: #94a3b8;
  font-size: 12px;
  line-height: 1.5;
}

.oa-action-panel {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 10px;
}

.oa-action-panel button {
  display: grid;
  grid-template-columns: auto minmax(0, 1fr);
  gap: 12px;
  align-items: center;
  min-height: 78px;
  border: 1px solid rgba(96, 165, 250, 0.18);
  border-radius: 14px;
  padding: 14px;
  text-align: left;
  background: rgba(30, 41, 59, 0.34);
  box-shadow: none;
}

.oa-action-panel button:hover {
  border-color: rgba(96, 165, 250, 0.5);
  background: rgba(37, 99, 235, 0.14);
}

.oa-action-panel button > span {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 38px;
  height: 38px;
  border-radius: 12px;
  color: #ffffff;
  background: linear-gradient(135deg, #2563eb, #0f766e);
  font-weight: 800;
}

.oa-action-panel strong {
  display: block;
  color: #f8fafc;
  font-size: 14px;
}

.oa-action-panel p {
  margin: 5px 0 0;
  color: #94a3b8;
  font-size: 12px;
  line-height: 1.45;
}

.leave-balance-grid {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 10px;
}

.leave-balance-grid article {
  border-color: rgba(148, 163, 184, 0.14);
  border-radius: 14px;
  background: rgba(15, 23, 42, 0.52);
}

.leave-balance-grid span {
  color: #64748b;
}

.leave-balance-grid strong {
  margin-top: 6px;
  color: #f8fafc;
  font-size: 26px;
}

.leave-balance-grid em {
  margin-top: 2px;
  font-style: normal;
}

.application-board {
  display: grid;
  grid-template-rows: auto 1fr;
  min-height: 0;
  overflow: hidden;
  margin-top: 2px;
}

.application-card {
  display: grid;
  gap: 8px;
  border: 1px solid rgba(148, 163, 184, 0.12);
  border-radius: 14px;
  padding: 13px;
  background: rgba(30, 41, 59, 0.38);
}

.employee-overview .console-section-title strong,
.employee-overview .application-card strong {
  color: #f8fafc;
}

.employee-overview .console-section-title span {
  color: #60a5fa;
}

.employee-overview .application-card p,
.employee-overview .application-card footer {
  color: #94a3b8;
}

.application-card .status-pill {
  width: fit-content;
  margin-bottom: 8px;
}

.application-card footer {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  border-top: 1px solid rgba(148, 163, 184, 0.1);
  padding-top: 8px;
}

.empty-hint {
  margin: 0;
  color: #64748b;
  font-size: 12px;
  line-height: 1.6;
}

.workflow-toolbar {
  display: flex;
  align-items: end;
  justify-content: space-between;
  gap: 12px;
}

.workflow-filters {
  display: flex;
  flex-wrap: wrap;
  gap: 10px;
}

.workflow-filters label {
  display: grid;
  gap: 6px;
  color: #64748b;
  font-size: 11px;
  font-weight: 700;
}

.workflow-filters select {
  min-width: 120px;
  border: 1px solid rgba(148, 163, 184, 0.2);
  border-radius: 10px;
  padding: 9px 10px;
  color: #e2e8f0;
  background: rgba(15, 23, 42, 0.72);
  outline: none;
}

.workflow-message {
  margin: 0;
  border-radius: 10px;
  padding: 10px 12px;
  font-size: 12px;
}

.workflow-message.success {
  color: #86efac;
  background: rgba(22, 163, 74, 0.12);
  border: 1px solid rgba(34, 197, 94, 0.22);
}

.workflow-message.error {
  color: #fecaca;
  background: rgba(220, 38, 38, 0.12);
  border: 1px solid rgba(248, 113, 113, 0.22);
}

.workflow-table-wrap {
  min-height: 0;
  overflow: auto;
  border: 1px solid rgba(148, 163, 184, 0.15);
  border-radius: 14px;
  background: rgba(15, 23, 42, 0.24);
}

.workflow-table {
  width: 100%;
  border-collapse: collapse;
  min-width: 760px;
}

.workflow-table th,
.workflow-table td {
  padding: 11px;
  border-bottom: 1px solid rgba(148, 163, 184, 0.12);
  text-align: left;
  vertical-align: top;
}

.workflow-table th {
  position: sticky;
  top: 0;
  z-index: 1;
  color: #94a3b8;
  background: rgba(15, 23, 42, 0.96);
  font-size: 11px;
  font-weight: 800;
}

.workflow-table tbody tr {
  cursor: pointer;
}

.workflow-table tbody tr.selected {
  background: rgba(37, 99, 235, 0.12);
}

.workflow-table td strong {
  display: block;
  color: #f8fafc;
  font-size: 13px;
  line-height: 1.4;
}

.workflow-table td span {
  display: block;
  margin-top: 5px;
  color: #94a3b8;
  font-size: 12px;
  line-height: 1.5;
  word-break: break-word;
}

.empty-cell {
  color: #64748b;
  text-align: center;
}

.status-pill {
  display: inline-flex;
  align-items: center;
  border-radius: 999px;
  padding: 6px 10px;
  font-size: 12px;
  font-weight: 700;
}

.status-pill.pending {
  color: #fef3c7;
  background: rgba(245, 158, 11, 0.14);
  border: 1px solid rgba(251, 191, 36, 0.24);
}

.status-pill.approved {
  color: #bbf7d0;
  background: rgba(22, 163, 74, 0.14);
  border: 1px solid rgba(74, 222, 128, 0.24);
}

.status-pill.rejected {
  color: #fecaca;
  background: rgba(220, 38, 38, 0.14);
  border: 1px solid rgba(248, 113, 113, 0.24);
}

.workflow-actions {
  display: flex;
  gap: 8px;
  align-items: center;
}

.approve-btn,
.reject-btn {
  border-radius: 9px;
  padding: 8px 11px;
  color: #ffffff;
  font-size: 12px;
  font-weight: 700;
}

.approve-btn {
  background: #16a34a;
}

.reject-btn {
  background: #dc2626;
}

.done-text {
  color: #64748b;
  font-size: 12px;
}

.modal-backdrop {
  position: fixed;
  inset: 0;
  z-index: 10;
  display: flex;
  align-items: center;
  justify-content: center;
  padding: 20px;
  background: rgba(2, 6, 23, 0.68);
  backdrop-filter: blur(8px);
}

.review-dialog,
.leave-dialog,
.ticket-form-dialog {
  width: min(520px, 100%);
  border: 1px solid rgba(148, 163, 184, 0.22);
  border-radius: 18px;
  padding: 18px;
  background: #0f172a;
  box-shadow: 0 24px 80px rgba(2, 6, 23, 0.55);
}

.review-dialog header,
.review-dialog footer,
.leave-dialog header,
.leave-dialog footer,
.ticket-form-dialog header,
.ticket-form-dialog footer {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
}

.review-dialog header span,
.leave-dialog header span,
.ticket-form-dialog header span {
  display: block;
  color: #60a5fa;
  font-size: 11px;
  font-weight: 800;
}

.review-dialog header strong,
.leave-dialog header strong,
.ticket-form-dialog header strong {
  display: block;
  margin-top: 4px;
  color: #f8fafc;
  font-size: 16px;
}

.ticket-form-dialog {
  width: min(720px, 100%);
  max-height: min(82vh, 760px);
  overflow-y: auto;
}

.ticket-form-dialog header p {
  margin: 6px 0 0;
  color: #94a3b8;
  font-size: 12px;
  line-height: 1.5;
}

.review-dialog textarea {
  width: 100%;
  min-height: 120px;
  margin: 16px 0;
}

.leave-dialog {
  width: min(680px, 100%);
}

.leave-form-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 12px;
  margin: 18px 0;
}

.ticket-form-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 12px;
  margin: 18px 0 14px;
}

.leave-form-grid select {
  border: 1px solid #cbd5e1;
  border-radius: 10px;
  padding: 10px 12px;
  color: #0f172a;
  background: #ffffff;
  outline: none;
}

.leave-dialog .field,
.ticket-form-dialog .field {
  margin-bottom: 0;
}

.leave-reason-field,
.auto-approve-field,
.ticket-form-field.wide {
  grid-column: 1 / -1;
}

.leave-reason-field textarea,
.ticket-form-field textarea {
  min-height: 92px;
}

.ticket-form-error {
  margin: 0 0 14px;
  border: 1px solid rgba(248, 113, 113, 0.26);
  border-radius: 10px;
  padding: 10px 12px;
  color: #fecaca;
  background: rgba(127, 29, 29, 0.22);
  font-size: 12px;
}

.auto-approve-field {
  display: flex;
  align-items: center;
  gap: 10px;
  color: #cbd5e1;
  font-size: 13px;
}

.auto-approve-field input {
  width: 16px;
  height: 16px;
  padding: 0;
}

.icon-close-btn {
  width: 34px;
  height: 34px;
  padding: 0;
  border-radius: 50%;
  color: #cbd5e1;
  background: rgba(30, 41, 59, 0.72);
}

.fold-card {
  border: 1px solid rgba(148, 163, 184, 0.16);
  border-radius: 14px;
  background: rgba(15, 23, 42, 0.4);
  overflow: hidden;
}

.fold-card summary {
  display: grid;
  grid-template-columns: auto 1fr auto;
  gap: 10px;
  align-items: center;
  min-height: 48px;
  padding: 12px 14px;
  cursor: pointer;
  list-style: none;
  user-select: none;
}

.fold-card summary::-webkit-details-marker {
  display: none;
}

.fold-card summary::before {
  content: "+";
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 22px;
  height: 22px;
  border-radius: 999px;
  color: #93c5fd;
  background: rgba(59, 130, 246, 0.14);
  border: 1px solid rgba(96, 165, 250, 0.28);
  font-weight: 700;
}

.fold-card[open] summary::before {
  content: "-";
}

.fold-card summary span {
  color: #60a5fa;
  font-size: 11px;
  font-weight: 800;
  letter-spacing: 0.08em;
}

.fold-card summary strong {
  color: #f8fafc;
  font-size: 13px;
}

.fold-card summary em {
  border-radius: 999px;
  padding: 5px 9px;
  color: #bfdbfe;
  background: rgba(37, 99, 235, 0.16);
  border: 1px solid rgba(96, 165, 250, 0.25);
  font-size: 11px;
  font-style: normal;
  font-weight: 700;
}

.text-reference-card {
  margin-top: 12px;
}

.reference-markdown {
  padding: 0 14px 14px;
}

.thinking-indicator {
  display: flex;
  justify-content: center;
  gap: 6px;
  padding: 16px;
}

.thinking-dot {
  width: 8px;
  height: 8px;
  border-radius: 50%;
  background: #60a5fa;
  animation: thinking 1.4s ease-in-out infinite;
}

.thinking-dot:nth-child(2) {
  animation-delay: 0.2s;
}

.thinking-dot:nth-child(3) {
  animation-delay: 0.4s;
}

@keyframes thinking {
  0%, 80%, 100% {
    transform: scale(0.6);
    opacity: 0.5;
  }
  40% {
    transform: scale(1);
    opacity: 1;
  }
}

@media (max-width: 900px) {
  :global(body) {
    height: auto;
    min-height: 100vh;
    overflow: auto;
  }

  .auth-page,
  :global(.page) {
    display: flex;
    flex-direction: column;
    height: auto;
    min-height: 100vh;
    padding: 12px;
    overflow: visible;
  }

  .login-panel,
  .left-panel,
  .chat-panel {
    width: 100%;
  }

  .left-panel {
    max-height: none;
    overflow: visible;
  }

  .agent-roster,
  .route-strip,
  .mcp-strip {
    grid-template-columns: 1fr;
  }

  .workflow-toolbar {
    align-items: stretch;
    flex-direction: column;
  }

  .admin-console,
  .employee-panel {
    grid-template-columns: 1fr;
  }

  .employee-panel {
    padding: 12px;
    overflow: visible;
  }

  .employee-overview {
    overflow: visible;
  }

  .employee-profile-card {
    grid-template-columns: 1fr;
    align-items: start;
  }

  .employee-contact {
    display: grid;
    grid-template-columns: 1fr;
  }

  .admin-kpis,
  .leave-balance-grid {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }

  .employee-dashboard,
  .oa-action-panel {
    grid-template-columns: 1fr;
  }

  .employee-directory,
  .admin-detail-panel {
    max-height: none;
  }
}

@media (max-width: 1180px) {
  .admin-console {
    grid-template-columns: 1fr;
  }

  .admin-detail-panel {
    overflow: visible;
  }

  .workflow-table {
    min-width: 720px;
  }
}

.metrics-panel {
  overflow: auto;
  padding: 24px;
  background: #f7f9fc;
  color: #142033;
}

.metrics-toolbar {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 18px;
  margin-bottom: 22px;
}

.metrics-toolbar h3 {
  margin: 5px 0 4px;
  color: #142033;
  font-size: 26px;
  letter-spacing: 0;
}

.metrics-toolbar p {
  margin: 0;
  color: #718096;
  font-size: 12px;
}

.console-eyebrow {
  color: #2774e6;
  font-size: 10px;
  font-weight: 800;
  letter-spacing: .12em;
}

.metrics-actions { display: flex; align-items: center; gap: 8px; }
.metrics-actions select {
  min-height: 34px;
  border: 1px solid #d8e0ec;
  border-radius: 8px;
  padding: 0 10px;
  background: white;
  color: #27364d;
}

.metrics-kpis {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 12px;
  margin-bottom: 12px;
}

.metrics-kpis article, .metrics-card {
  border: 1px solid #e0e7f0;
  border-radius: 10px;
  background: white;
  box-shadow: 0 8px 20px rgba(37, 58, 91, .05);
}

.metrics-kpis article { padding: 16px; }
.metrics-kpis span, .metrics-kpis em { display: block; color: #718096; font-size: 11px; font-style: normal; }
.metrics-kpis strong { display: block; margin: 8px 0 3px; color: #142033; font-size: 28px; }
.metrics-kpis em { color: #1a9b73; }
.metrics-kpis .danger-number { color: #d65c5c; }

.metrics-grid { display: grid; grid-template-columns: minmax(0, 1.3fr) minmax(280px, .7fr); gap: 12px; }
.metrics-card { min-height: 240px; padding: 18px; }
.metrics-card .console-section-title { margin-bottom: 16px; }
.metrics-card .console-section-title strong { color: #142033; }
.tool-row { display: grid; grid-template-columns: 26px minmax(110px, 1fr) minmax(80px, 1.2fr) 34px 42px; align-items: center; gap: 8px; min-height: 34px; border-bottom: 1px solid #eef2f7; }
.tool-row b { color: #9aa8b9; font-size: 11px; }
.tool-row span, .tool-row strong { color: #36445a; font-size: 12px; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.tool-row em { color: #1a9b73; font-size: 11px; font-style: normal; text-align: right; }
.tool-bar { height: 6px; overflow: hidden; border-radius: 4px; background: #edf2f7; }
.tool-bar i { display: block; height: 100%; border-radius: inherit; background: #4c8df6; }
.status-summary { display: grid; grid-template-columns: repeat(3, 1fr); gap: 8px; margin-bottom: 26px; }
.status-summary div { padding: 12px; border-radius: 8px; background: #f5f8fc; }
.status-summary span { display: block; color: #718096; font-size: 11px; }
.status-summary strong { display: block; margin-top: 7px; color: #142033; font-size: 22px; }
.metrics-health { display: flex; align-items: center; gap: 10px; border-top: 1px solid #eef2f7; padding-top: 17px; }
.health-dot { width: 9px; height: 9px; border-radius: 50%; background: #26b487; box-shadow: 0 0 0 4px #dff6ed; }
.metrics-health strong { color: #26364d; font-size: 13px; }
.metrics-health p { margin: 3px 0 0; color: #718096; font-size: 11px; }

@media (max-width: 560px) {
  .login-panel,
  .employee-overview,
  .employee-directory {
    padding: 14px;
  }

  .employee-toolbar {
    align-items: stretch;
    flex-direction: column;
  }

  .employee-toolbar .secondary-btn {
    width: 100%;
  }

  .admin-kpis,
  .leave-balance-grid {
    grid-template-columns: 1fr;
  }

  .oa-action-panel button {
    min-height: auto;
  }

  .employee-avatar-lg {
    width: 50px;
    height: 50px;
    flex-basis: 50px;
  }

  .leave-form-grid {
    grid-template-columns: 1fr;
  }

  .ticket-form-grid {
    grid-template-columns: 1fr;
  }

  .metrics-panel { padding: 16px; }
  .metrics-toolbar { flex-direction: column; }
  .metrics-actions { width: 100%; }
  .metrics-actions select, .metrics-actions button { flex: 1; }
  .metrics-kpis, .metrics-grid { grid-template-columns: 1fr; }
  .tool-row { grid-template-columns: 24px minmax(85px, 1fr) 74px 28px 38px; }
}
</style>

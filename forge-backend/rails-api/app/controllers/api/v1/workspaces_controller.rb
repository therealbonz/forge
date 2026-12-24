module Api
  module V1
    class WorkspacesController < ApplicationController
      def state
        gh = GithubClient.new
        gh_repos =
          if gh.active?
            begin
              gh.list_repos(limit: 12)
            rescue StandardError
              []
            end
          else
            []
          end

        workspaces = Workspace.all.map { |w| serialize_workspace(w, gh_repos) }
        latest_diff_run = AgentRun.where("jsonb_array_length(diffs) > 0").order(updated_at: :desc).first

        render json: {
          github_configured: gh.active?,
          github_authenticated: gh.token_configured?,
          workspaces: workspaces,
          agents: AgentProfile.order(:id).map { |a| serialize_agent(a) },
          approvals: ApprovalGate.order(created_at: :desc).map { |g| serialize_approval(g) },
          policies: SecurityPolicy.order(:id).map { |p| serialize_policy(p) },
          messages: ChatMessage.order(:created_at).map { |m| serialize_message(m) },
          diff_notes: DiffNote.order(:created_at).group_by(&:file_id).transform_values { |rows| rows.map(&:body) },
          diffs: latest_diff_run ? latest_diff_run.diffs : []
        }
      end

      private

      def serialize_workspace(w, gh_repos)
        repos = gh_repos.any? && w.id == "billing-api" ? gh_repos : w.repos
        {
          id: w.id,
          org: w.org,
          name: w.name,
          stack: gh_repos.any? && w.id == "billing-api" ? "GitHub Live · #{gh_repos.length} repos" : w.stack,
          branch: w.branch,
          ciStatus: w.ci_status,
          repos: repos
        }
      end

      def serialize_agent(a)
        {
          id: a.id, name: a.name, initials: a.initials, role: a.role, status: a.status.upcase,
          modelVps: a.model_vps, modelLocal: a.model_local, lastAction: a.last_action,
          permissions: a.permissions, autoMode: a.auto_mode, recentLogs: a.recent_logs
        }
      end

      def serialize_approval(g)
        pr_url = g.meta.is_a?(Hash) ? g.meta["pr_url"] : nil
        can_revise = g.meta.is_a?(Hash) && g.meta["branch_name"].present? && g.meta["repo_full_name"].present?
        {
          id: g.id, workspaceId: g.workspace_id, title: g.title, summary: g.summary,
          agentName: g.agent_name, risk: g.risk.upcase, status: g.status.upcase,
          fileCount: g.file_count, checksSummary: g.checks_summary,
          commandPreview: g.command_preview, prUrl: pr_url, canRevise: can_revise
        }
      end

      def serialize_policy(p)
        { id: p.id, label: p.label, description: p.description, enabled: p.enabled }
      end

      def serialize_message(m)
        {
          id: m.id, isUser: m.is_user, senderLabel: m.sender_label, text: m.text,
          timestamp: m.timestamp_label, via: m.via, badge: m.badge,
          badgePositive: m.badge_positive, steps: m.steps, linkAction: m.link_action,
          approvalId: m.approval_id
        }
      end
    end
  end
end

require "securerandom"

module Api
  module V1
    class ApprovalsController < ApplicationController
      def index
        render json: ApprovalGate.order(:id)
      end

      def resolve
        gate = ApprovalGate.find(params[:id])
        approve = ActiveModel::Type::Boolean.new.cast(params[:approve])

        if approve && gate.meta.is_a?(Hash) && gate.meta["branch_name"].present? && gate.meta["repo_full_name"].present?
          if gate.meta["pr_url"].present?
            gate.update!(status: "approved")
            return render json: {
              id: gate.id,
              status: "APPROVED",
              title: gate.title,
              pr_url: gate.meta["pr_url"],
              pr_number: gate.meta["pr_number"]
            }
          end

          begin
            repo_full_name = gate.meta["repo_full_name"]
            owner, repo = repo_full_name.split("/", 2)
            branch_name = gate.meta["branch_name"]
            base_branch = gate.meta["base_branch"].presence || "main"
            commit_msg = gate.meta["commit_message"].presence || gate.title
            run_id = gate.meta["run_id"].presence || gate.workspace_id
            token = ENV["GITHUB_TOKEN"].to_s.strip

            push_res = SandboxClient.new.git_push(
              workspace_id: run_id,
              branch_name: branch_name,
              commit_message: commit_msg,
              github_token: token
            )
            pr = GithubClient.new(token: token).create_pull_request(
              owner: owner,
              repo: repo,
              title: commit_msg.to_s[0, 120],
              body: "#{gate.summary}\n\n_Created by Forge Command Center (run `#{run_id}`, checks: #{gate.checks_summary})_",
              head: branch_name,
              base: base_branch
            )
            pr_url = pr["html_url"]
            pr_number = pr["number"]
            updated_meta = gate.meta.merge(
              "pr_url" => pr_url,
              "pr_number" => pr_number,
              "commit_sha" => push_res["commit_sha"]
            )
            gate.update!(status: "approved", meta: updated_meta)

            msg_id = "pr-#{SecureRandom.hex(5)}"
            ts = Time.current.strftime("%H:%M")
            link_action = {
              label: "Open PR ##{pr_number} on GitHub",
              targetTab: "REVIEW",
              externalUrl: pr_url
            }
            ChatMessage.create!(
              id: msg_id,
              workspace_id: gate.workspace_id,
              is_user: false,
              sender_label: "GitHub Agent",
              text: "Pushed #{branch_name} (#{push_res['commit_sha']}) and opened PR ##{pr_number}: #{pr_url}",
              timestamp_label: ts,
              badge: "PR ##{pr_number}",
              badge_positive: true,
              steps: [
                { label: "Pushed branch #{branch_name}", status: "done" },
                { label: "Opened PR ##{pr_number} -> #{base_branch}", status: "done" }
              ],
              link_action: link_action,
              approval_id: gate.id
            )

            safe_cleanup_workspace(run_id)

            broadcast_event(
              event: "approval_resolved",
              approval_id: gate.id,
              status: "APPROVED",
              title: gate.title,
              pr_url: pr_url,
              pr_number: pr_number
            )
            broadcast_event(
              event: "message_upserted",
              run_id: run_id,
              workspace_id: gate.workspace_id,
              message_id: msg_id,
              sender_label: "GitHub Agent",
              text: "Pushed #{branch_name} (#{push_res['commit_sha']}) and opened PR ##{pr_number}: #{pr_url}",
              badge: "PR ##{pr_number}",
              badge_positive: true,
              timestamp: ts,
              steps: [
                { label: "Pushed branch #{branch_name}", status: "done" },
                { label: "Opened PR ##{pr_number} -> #{base_branch}", status: "done" }
              ],
              link_label: link_action[:label],
              link_tab: link_action[:targetTab],
              external_url: pr_url,
              approval_id: gate.id
            )

            return render json: {
              id: gate.id,
              status: "APPROVED",
              title: gate.title,
              pr_url: pr_url,
              pr_number: pr_number,
              commit_sha: push_res["commit_sha"]
            }
          rescue StandardError => e
            return render json: {
              id: gate.id,
              status: gate.status.upcase,
              title: gate.title,
              error: e.message
            }, status: :unprocessable_entity
          end
        end

        gate.update!(status: approve ? "approved" : "rejected")

        if !approve && gate.meta.is_a?(Hash) && gate.meta["run_id"].present?
          safe_cleanup_workspace(gate.meta["run_id"])
        end

        if approve && gate.id == "apr-1"
          AgentProfile.where(id: "security").update_all(status: "idle")
        end

        broadcast_event(
          event: "approval_resolved",
          approval_id: gate.id,
          status: gate.status.upcase,
          title: gate.title
        )

        render json: { id: gate.id, status: gate.status.upcase, title: gate.title }
      end

      private

      def safe_cleanup_workspace(run_id)
        return unless run_id.to_s.start_with?("run-")

        SandboxClient.new.cleanup_workspace(workspace_id: run_id)
      rescue StandardError => e
        Rails.logger.warn("[sandbox cleanup] skipped for #{run_id}: #{e.message}") if defined?(Rails)
      end
    end
  end
end

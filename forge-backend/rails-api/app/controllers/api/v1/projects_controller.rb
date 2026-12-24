require "securerandom"

module Api
  module V1
    class ProjectsController < ApplicationController
      def templates
        render json: { templates: ProjectTemplates.list }
      end

      def scaffold
        prompt = params[:prompt].to_s.strip
        parsed = prompt.present? ? ProjectTemplates.detect_from_prompt(prompt) : {}

        raw_template = params[:template].to_s.strip.presence || parsed[:template]
        raw_name = params[:name].to_s.strip.presence || parsed[:name]
        description = params[:description].to_s.strip.presence || parsed[:description].to_s
        is_private =
          if params.key?(:private)
            ActiveModel::Type::Boolean.new.cast(params[:private])
          else
            parsed.key?(:private) ? parsed[:private] : true
          end

        if raw_template.blank? || !ProjectTemplates.valid_id?(raw_template)
          return render json: {
            error: "Choose a template (rails, nextjs, go, android) or mention it in your prompt."
          }, status: :unprocessable_entity
        end

        repo_name = ProjectTemplates.sanitize_repo_name(raw_name)
        if repo_name.empty?
          return render json: {
            error: "Provide a valid repo name (e.g. 'pulse-api' or mention 'called pulse-api')."
          }, status: :unprocessable_entity
        end

        token = ENV["GITHUB_TOKEN"].to_s.strip
        if token.empty?
          return render json: { error: "GITHUB_TOKEN is required on the server to create repositories." }, status: :unprocessable_entity
        end

        tpl_meta = ProjectTemplates.find(raw_template)
        files = ProjectTemplates.build(template: raw_template, name: repo_name, description: description)
        gh_repo = GithubClient.new(token: token).create_repo(
          name: repo_name,
          description: description.presence || "Scaffolded by Forge (#{tpl_meta[:label]})",
          private: is_private,
          auto_init: false
        )

        scaffold_ws_id = "scaffold-#{SecureRandom.hex(5)}"
        push_res = SandboxClient.new.git_init_push(
          workspace_id: scaffold_ws_id,
          repo_full_name: gh_repo[:full_name],
          branch: gh_repo[:default_branch],
          files: files,
          commit_message: "Initial #{tpl_meta[:label]} scaffold by Forge",
          github_token: token
        )

        ws = Workspace.find_or_initialize_by(id: repo_name)
        ws.assign_attributes(
          org: gh_repo[:owner].presence || ENV["GITHUB_DEFAULT_OWNER"].presence || "forge",
          name: repo_name,
          stack: tpl_meta[:label],
          branch: gh_repo[:default_branch],
          ci_status: "passing",
          repos: [
            {
              id: gh_repo[:full_name],
              fullName: gh_repo[:full_name],
              branch: gh_repo[:default_branch],
              updatedAgo: "just now",
              ciPassing: true,
              private: gh_repo[:private],
              description: description,
              files: files.keys.map { |p| { path: p, size: "#{files[p].bytesize} B", state: "clean" } },
              commits: [
                {
                  sha: push_res["commit_sha"],
                  message: "Initial #{tpl_meta[:label]} scaffold by Forge",
                  author: "Forge Agent",
                  timeAgo: "just now"
                }
              ]
            }
          ]
        )
        ws.save!

        msg_id = "scaf-#{SecureRandom.hex(5)}"
        ts = Time.current.strftime("%H:%M")
        link_action = {
          label: "Open #{gh_repo[:full_name]} on GitHub",
          targetTab: "REVIEW",
          externalUrl: gh_repo[:html_url]
        }
        ChatMessage.create!(
          id: msg_id,
          workspace_id: ws.id,
          is_user: false,
          sender_label: "Scaffold Agent",
          text: "Created #{gh_repo[:private] ? 'private' : 'public'} repo #{gh_repo[:full_name]} (#{tpl_meta[:label]}) with #{files.size} files and pushed initial commit #{push_res['commit_sha']}: #{gh_repo[:html_url]}",
          timestamp_label: ts,
          badge: "Repo created",
          badge_positive: true,
          steps: [
            { label: "Created GitHub repo #{gh_repo[:full_name]}", status: "done" },
            { label: "Generated #{files.size} #{tpl_meta[:label]} files", status: "done" },
            { label: "Pushed initial commit #{push_res['commit_sha']} -> #{gh_repo[:default_branch]}", status: "done" }
          ],
          link_action: link_action
        )

        serialized_ws = {
          id: ws.id,
          org: ws.org,
          name: ws.name,
          stack: ws.stack,
          branch: ws.branch,
          ciStatus: ws.ci_status,
          repos: ws.repos
        }

        broadcast_event(
          event: "workspace_created",
          workspace: serialized_ws
        )
        broadcast_event(
          event: "message_upserted",
          run_id: scaffold_ws_id,
          workspace_id: ws.id,
          message_id: msg_id,
          sender_label: "Scaffold Agent",
          text: "Created #{gh_repo[:private] ? 'private' : 'public'} repo #{gh_repo[:full_name]} (#{tpl_meta[:label]}) with #{files.size} files and pushed initial commit #{push_res['commit_sha']}: #{gh_repo[:html_url]}",
          badge: "Repo created",
          badge_positive: true,
          timestamp: ts,
          steps: [
            { label: "Created GitHub repo #{gh_repo[:full_name]}", status: "done" },
            { label: "Generated #{files.size} #{tpl_meta[:label]} files", status: "done" },
            { label: "Pushed initial commit #{push_res['commit_sha']} -> #{gh_repo[:default_branch]}", status: "done" }
          ],
          link_label: link_action[:label],
          link_tab: link_action[:targetTab],
          external_url: gh_repo[:html_url]
        )

        render json: {
          workspace: serialized_ws,
          repo: gh_repo,
          template: tpl_meta,
          commit_sha: push_res["commit_sha"],
          files_created: files.size
        }, status: :created
      rescue StandardError => e
        render json: { error: e.message }, status: :unprocessable_entity
      end
    end
  end
end

module Api
  module V1
    class GithubController < ApplicationController
      def status
        render json: GithubClient.new.status
      end

      def repos
        client = GithubClient.new
        unless client.active?
          return render json: { configured: false, repos: [] }
        end

        render json: { configured: true, repos: client.list_repos }
      rescue StandardError => e
        render json: { configured: false, error: e.message, repos: [] }, status: :bad_gateway
      end

      def show_repo
        detail = GithubClient.new.repo_detail(owner: params[:owner], repo: params[:repo])
        render json: detail
      rescue StandardError => e
        render json: { error: e.message }, status: :bad_gateway
      end

      def create_pr
        pr = GithubClient.new.create_pull_request(
          owner: params[:owner],
          repo: params[:repo],
          title: params.require(:title),
          body: params[:body].to_s,
          head: params.require(:head),
          base: params[:base].presence || "main"
        )
        render json: {
          number: pr["number"],
          title: pr["title"],
          url: pr["html_url"],
          state: pr["state"]
        }, status: :created
      rescue StandardError => e
        render json: { error: e.message }, status: :unprocessable_entity
      end
    end
  end
end

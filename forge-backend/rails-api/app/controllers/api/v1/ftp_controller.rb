module Api
  module V1
    class FtpController < ApplicationController
      def list
        result = build_client.list(path: params[:path].presence || "/")
        render json: result
      rescue StandardError => e
        render json: { error: e.message }, status: :unprocessable_entity
      end

      def read
        result = build_client.read_file(path: params.require(:path))
        render json: result
      rescue StandardError => e
        render json: { error: e.message }, status: :unprocessable_entity
      end

      def upload
        result = build_client.upload_file(
          path: params.require(:path),
          content: params[:content],
          content_base64: params[:content_base64]
        )
        render json: result, status: :created
      rescue StandardError => e
        render json: { error: e.message }, status: :unprocessable_entity
      end

      def mkdir
        result = build_client.mkdir(path: params.require(:path))
        render json: result, status: :created
      rescue StandardError => e
        render json: { error: e.message }, status: :unprocessable_entity
      end

      def delete
        is_dir = ActiveModel::Type::Boolean.new.cast(params[:is_dir])
        result = build_client.delete(path: params.require(:path), is_dir: is_dir)
        render json: result
      rescue StandardError => e
        render json: { error: e.message }, status: :unprocessable_entity
      end

      def rename
        result = build_client.rename(from: params.require(:from), to: params.require(:to))
        render json: result
      rescue StandardError => e
        render json: { error: e.message }, status: :unprocessable_entity
      end

      private

      def build_client
        FtpClientService.new(
          host: params.require(:host),
          port: params[:port].presence || 21,
          username: params[:username].presence || "anonymous",
          password: params[:password].to_s,
          use_tls: ActiveModel::Type::Boolean.new.cast(params[:use_tls])
        )
      end
    end
  end
end

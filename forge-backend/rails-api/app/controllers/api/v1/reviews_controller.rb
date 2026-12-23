module Api
  module V1
    class ReviewsController < ApplicationController
      def create_note
        note = DiffNote.create!(
          file_id: params[:file_id],
          body: params.require(:body).to_s.strip,
          author: params[:author].presence || "You"
        )
        broadcast_event(event: "diff_note_added", file_id: note.file_id, body: note.body)
        render json: { id: note.id, fileId: note.file_id, body: note.body }, status: :created
      end
    end
  end
end

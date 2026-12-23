Rails.application.routes.draw do
  mount ActionCable.server => "/cable"

  namespace :api do
    namespace :v1 do
      get "health", to: "health#show"
      get "ping", to: "health#ping"
      get "state", to: "workspaces#state"

      resources :runs, only: [:create]
      resources :agents, only: [:index, :update]
      resources :policies, only: [:index, :update]
      resources :approvals, only: [:index] do
        member do
          post :resolve
        end
      end

      post "diffs/:file_id/notes", to: "reviews#create_note"
      post "shell/exec", to: "shell#exec"

      namespace :internal do
        post "runs/:run_id/events", to: "orchestrator_events#create"
      end
    end
  end
end

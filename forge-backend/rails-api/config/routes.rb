Rails.application.routes.draw do
  mount ActionCable.server => "/cable"

  namespace :api do
    namespace :v1 do
      get "health", to: "health#show"
      get "ping", to: "health#ping"
      get "state", to: "workspaces#state"
      get "templates", to: "projects#templates"
      post "projects/scaffold", to: "projects#scaffold"

      resources :runs, only: [:create]
      resources :agents, only: [:index, :update]
      resources :policies, only: [:index, :update]
      resources :approvals, only: [:index] do
        member do
          post :resolve
          post :revise
        end
      end

      post "diffs/:file_id/notes", to: "reviews#create_note"
      post "shell/exec", to: "shell#exec"

      get "github/status", to: "github#status"
      get "github/repos", to: "github#repos"
      get "github/repos/:owner/:repo", to: "github#show_repo", constraints: { repo: /[^\/]+/ }
      post "github/repos/:owner/:repo/pulls", to: "github#create_pr", constraints: { repo: /[^\/]+/ }

      post "ftp/list", to: "ftp#list"
      post "ftp/read", to: "ftp#read"
      post "ftp/upload", to: "ftp#upload"
      post "ftp/mkdir", to: "ftp#mkdir"
      post "ftp/delete", to: "ftp#delete"
      post "ftp/rename", to: "ftp#rename"

      namespace :internal do
        post "runs/:run_id/events", to: "orchestrator_events#create"
      end
    end
  end
end

require_relative "boot"

require "rails"
require "active_model/railtie"
require "active_job/railtie"
require "active_record/railtie"
require "action_controller/railtie"
require "action_cable/engine"

Bundler.require(*Rails.groups)

module ForgeApi
  class Application < Rails::Application
    config.load_defaults 8.0
    config.api_only = true
    config.active_job.queue_adapter = :sidekiq
    config.action_cable.mount_path = "/cable"
    config.action_cable.disable_request_forgery_protection = true
    config.filter_parameters += %i[password token api_token content_base64]
  end
end

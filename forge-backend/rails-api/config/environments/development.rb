Rails.application.configure do
  config.enable_reloading = true
  config.eager_load = false
  config.consider_all_requests_local = true
  config.log_level = :info
  config.active_record.migration_error = :page_load
  config.hosts.clear
end

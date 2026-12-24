require "minitest/autorun"
require_relative "../app/services/project_templates"

class ProjectTemplatesTest < Minitest::Test
  def test_builds_all_four_templates_cleanly
    %w[rails nextjs go android].each do |tpl|
      files = ProjectTemplates.build(template: tpl, name: "Pulse API!", description: "Test service")
      assert files.key?("README.md"), "#{tpl} missing README.md"
      assert files.key?(".gitignore"), "#{tpl} missing .gitignore"
      files.each_key do |path|
        refute_includes path, ".."
        refute path.start_with?(".git/")
        refute path == ".env"
      end
    end
  end

  def test_detects_template_name_and_visibility_from_prompt
    res = ProjectTemplates.detect_from_prompt("Spin up a new public Go API repo called telemetry-svc")
    assert_equal "go", res[:template]
    assert_equal "telemetry-svc", res[:name]
    assert_equal false, res[:private]

    res2 = ProjectTemplates.detect_from_prompt("Create a private Next.js dashboard named ops-hub")
    assert_equal "nextjs", res2[:template]
    assert_equal "ops-hub", res2[:name]
    assert_equal true, res2[:private]

    res3 = ProjectTemplates.detect_from_prompt("Scaffold an Android Compose app called field-notes")
    assert_equal "android", res3[:template]
    assert_equal "field-notes", res3[:name]
    assert_equal true, res3[:private]
  end

  def test_rejects_unknown_template_and_sanitizes_names
    assert_raises(ArgumentError) do
      ProjectTemplates.build(template: "cobol", name: "legacy")
    end
    assert_equal "my-cool-app", ProjectTemplates.sanitize_repo_name("  My Cool App!! ")
    assert_equal "app123demo", ProjectTemplates.sanitize_kotlin_pkg("123-demo")
  end
end

require "minitest/autorun"
require_relative "../app/services/ftp_client_service"

class FtpServiceTest < Minitest::Test
  def test_parses_unix_directory_and_file_entries
    dir = FtpClientService.parse_list_line("drwxr-xr-x 2 bonz bonz 4096 Dec 22 21:00 public_html", "/")
    assert_equal "public_html", dir[:name]
    assert_equal "/public_html", dir[:path]
    assert_equal true, dir[:isDir]
    assert_equal 4096, dir[:size]

    file = FtpClientService.parse_list_line("-rw-r--r-- 1 bonz bonz 1280 Dec 22 21:05 index.html", "/public_html")
    assert_equal "index.html", file[:name]
    assert_equal "/public_html/index.html", file[:path]
    assert_equal false, file[:isDir]
    assert_equal 1280, file[:size]
  end

  def test_skips_dot_entries_and_total_header
    assert_nil FtpClientService.parse_list_line("total 16", "/")
    assert_nil FtpClientService.parse_list_line("drwxr-xr-x 2 bonz bonz 4096 Dec 22 21:00 .", "/")
    assert_nil FtpClientService.parse_list_line("drwxr-xr-x 2 bonz bonz 4096 Dec 22 21:00 ..", "/")
  end

  def test_parses_symlink_entry
    sym = FtpClientService.parse_list_line("lrwxrwxrwx 1 root root 11 Dec 20 09:00 current -> releases/v2", "/var")
    assert_equal "current", sym[:name]
    assert_equal "/var/current", sym[:path]
    assert_equal true, sym[:isDir]
  end

  def test_rejects_empty_host
    assert_raises(ArgumentError) do
      FtpClientService.new(host: "   ")
    end
  end
end

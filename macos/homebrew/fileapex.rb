cask "fileapex" do
  arch arm: "Silicon", intel: "Intel"

  version "0.25.0"
  sha256 arm:   "REPLACE_WITH_NOTARIZED_SILICON_DMG_SHA256",
         intel: "REPLACE_WITH_NOTARIZED_INTEL_DMG_SHA256"

  url "https://github.com/byhowiecreations/FileApex/releases/download/v#{version}/FileApex-v#{version}-#{arch}.dmg",
      verified: "github.com/byhowiecreations/FileApex/"
  name "FileApex"
  desc "Local-first peer-to-peer file explorer and transfer app"
  homepage "https://getfileapex.com/"

  livecheck do
    url :url
    strategy :github_latest
  end

  auto_updates true
  depends_on macos: :sonoma

  app "FileApex.app"

  uninstall quit: "com.fileapex"

  # The background service is removed here only: under uninstall, an upgrade would switch it off for good.
  zap launchctl: "com.fileapex.service",
      trash:     [
        "~/.fileapex",
        "~/Library/Application Scripts/75R57SAG7F.group.com.fileapex",
        "~/Library/Application Scripts/com.fileapex.BulletinShareExtension",
        "~/Library/Application Scripts/com.fileapex.FinderMenu",
        "~/Library/Application Scripts/com.fileapex.IntentsExtension",
        "~/Library/Application Scripts/com.fileapex.ShareExtension",
        "~/Library/Application Scripts/com.fileapex.WidgetExtension",
        "~/Library/Application Support/com.fileapex",
        "~/Library/Containers/com.fileapex.BulletinShareExtension",
        "~/Library/Containers/com.fileapex.FinderMenu",
        "~/Library/Containers/com.fileapex.IntentsExtension",
        "~/Library/Containers/com.fileapex.ShareExtension",
        "~/Library/Containers/com.fileapex.WidgetExtension",
        "~/Library/Group Containers/75R57SAG7F.group.com.fileapex",
        "~/Library/LaunchAgents/com.fileapex.service.plist",
        "~/Library/Logs/FileApex",
        "~/Library/Preferences/com.fileapex.plist",
      ]
end

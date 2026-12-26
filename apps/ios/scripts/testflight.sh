#!/bin/sh
# Archive the app, sign it for the App Store and upload it to App Store Connect for TestFlight.
# Run on a Mac with Xcode signed in to the team's Apple account (Xcode > Settings > Accounts):
#
#   scripts/testflight.sh 2          # build number 2, higher than any build already uploaded
#   scripts/testflight.sh 2 --check  # same, but stop at build/upload/Twistgrip.ipa without uploading
set -eu
cd "$(dirname "$0")/.."

build="${1:-}"
case "$build" in
  ''|*[!0-9]*) echo "usage: scripts/testflight.sh <build-number> [--check]" >&2; exit 2 ;;
esac
destination=upload
[ "${2:-}" = "--check" ] && destination=export

# Xcode's export copies with rsync and fails with "Copy failed" under Homebrew's rsync 3.x,
# so the system tools go first.
export PATH="/usr/bin:/bin:/usr/sbin:/sbin:$PATH"

xcodegen generate -q
rm -rf build/Twistgrip.xcarchive build/upload
mkdir -p build

# Archive unsigned. The export signs it for the App Store with Apple's cloud-managed
# distribution certificate, so this Mac needs no Apple Development key of its own.
xcodebuild -project Twistgrip.xcodeproj -scheme Twistgrip -configuration Release \
  -destination 'generic/platform=iOS' -archivePath build/Twistgrip.xcarchive \
  CURRENT_PROJECT_VERSION="$build" CODE_SIGNING_ALLOWED=NO -quiet archive

# The export keeps only the entitlements it finds in the archive, and an unsigned one has none. A
# throwaway local signature carries them; the export replaces it.
app=build/Twistgrip.xcarchive/Products/Applications/Twistgrip.app
codesign --force --sign - "$app"/PlugIns/*.appex
codesign --force --sign - --entitlements Twistgrip/Twistgrip.entitlements "$app"

team=$(sed -n 's/^ *DEVELOPMENT_TEAM: *//p' project.yml | head -1)
cat > build/ExportOptions.plist <<PLIST
<?xml version="1.0" encoding="UTF-8"?>
<!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
<plist version="1.0"><dict>
  <key>method</key><string>app-store-connect</string>
  <key>destination</key><string>$destination</string>
  <key>teamID</key><string>$team</string>
  <key>signingStyle</key><string>automatic</string>
  <key>manageAppVersionAndBuildNumber</key><false/>
  <key>uploadSymbols</key><true/>
</dict></plist>
PLIST

xcodebuild -exportArchive -archivePath build/Twistgrip.xcarchive -exportPath build/upload \
  -exportOptionsPlist build/ExportOptions.plist -allowProvisioningUpdates

if [ "$destination" = export ]; then
  rm -rf build/check && mkdir build/check
  unzip -q build/upload/Twistgrip.ipa -d build/check
  if ! codesign -d --entitlements - build/check/Payload/Twistgrip.app 2>/dev/null | grep -q associated-domains; then
    echo "The signed app has lost its associated domains, so invite links won't open it." >&2
    exit 1
  fi
  echo "Signed, not uploaded: build/upload/Twistgrip.ipa (build $build)"
else
  echo "Uploaded build $build. App Store Connect processes it before it shows in TestFlight."
fi

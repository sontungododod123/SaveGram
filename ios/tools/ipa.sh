#!/bin/bash
# Packs an unsigned build as an IPA. Sideloadly signs it again with the Apple ID of whoever installs it, so an ad-hoc signature is enough.
set -euo pipefail
cd "$(dirname "$0")/.."
# Made with an older SDK, the app is kept out of the column with the clock on an iPhone Duo, and its tabs stay at the bottom.
[ "$(printf '27.1\n%s\n' "$(xcrun --sdk iphoneos --show-sdk-version)" | sort -V | head -1)" = 27.1 ]
xcodegen generate -q
xcodebuild -project SaveGram.xcodeproj -scheme SaveGram -configuration Release -destination 'generic/platform=iOS' -derivedDataPath build/ipa CODE_SIGNING_ALLOWED=NO build > build-ipa.log 2>&1 || { grep -E 'error:' build-ipa.log | sort -u | head -60; exit 1; }
rm -rf build/out && mkdir -p build/out/Payload
ditto build/ipa/Build/Products/Release-iphoneos/SaveGram.app build/out/Payload/SaveGram.app
app=build/out/Payload/SaveGram.app
version=$(plutil -extract CFBundleShortVersionString raw "$app/Info.plist")
for part in Share Live; do
  one="$app/PlugIns/SaveGram$part.appex"
  # iOS refuses an app whose extensions have another version, or an id that does not begin with the app's.
  [ "$(plutil -extract CFBundleShortVersionString raw "$one/Info.plist")" = "$version" ]
  case "$(plutil -extract CFBundleIdentifier raw "$one/Info.plist")" in com.savegram.ios.*) ;; *) exit 1 ;; esac
  codesign --force --sign - --timestamp=none "$one"
done
codesign --force --sign - --timestamp=none "$app"
codesign --verify --deep --strict "$app"
[ "$(lipo -archs "$app/SaveGram")" = arm64 ]
! grep -rq 'NASA Space Center' "$app/SaveGram"   # the made-up data of the tests stays out
(cd build/out && zip -qry SaveGram.ipa Payload)
echo "SaveGram $version, $(du -h build/out/SaveGram.ipa | cut -f1)"

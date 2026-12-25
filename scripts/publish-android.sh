#!/usr/bin/env bash
# Publish a signed production APK on the Bliss server: the landing page offers it,
# and installed apps update themselves to it the next time they open.
#   scripts/publish-android.sh native-android/app/build/outputs/apk/release/app-release.apk
set -euo pipefail
apk=${1:?usage: publish-android.sh path/to/app-release.apk}
host=${BLISS_HOST:-sirajju@192.168.1.230}
sdk=${ANDROID_HOME:-$LOCALAPPDATA/Android/Sdk}
tools=$(ls -d "$sdk"/build-tools/* | sort -V | tail -1)
badge=$("$tools/aapt2" dump badging "$apk" | head -1)
pkg=$(sed -n "s/^package: name='\([^']*\)'.*/\1/p" <<<"$badge")
code=$(sed -n "s/.*versionCode='\([0-9]*\)'.*/\1/p" <<<"$badge")
name=$(sed -n "s/.*versionName='\([^']*\)'.*/\1/p" <<<"$badge")
[ "$pkg" = app.bliss.messenger ] || { echo "not the production app ($pkg)"; exit 1; }
"$tools/apksigner.bat" verify --print-certs "$apk" | grep -q "CN=Bliss Messenger" || { echo "not signed with the Bliss release key"; exit 1; }
echo "publishing Bliss $name ($code)"
scp -q "$apk" "$host:bliss/bliss.apk.new"
ssh -T "$host" "cd ~/bliss && chmod 644 bliss.apk.new && mv bliss.apk.new bliss.apk && echo '$name $code' > bliss.apk.version"
echo "done: apps update to $name when next opened"

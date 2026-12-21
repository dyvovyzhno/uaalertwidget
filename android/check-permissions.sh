#!/usr/bin/env bash
# Fails when an APK asks for a permission to install or remove apps. Google Play Protect blocks a sideloaded app
# with one of these as harmful ("Harmful app blocked"), whatever it does with it, so the app must never have them,
# not even through a library. Usage: bash check-permissions.sh app.apk [more.apk ...]
set -euo pipefail
build_tools=$(ls -d "$ANDROID_HOME"/build-tools/* | sort -V | tail -n1)
banned='android\.permission\.(REQUEST_INSTALL_PACKAGES|REQUEST_DELETE_PACKAGES|UPDATE_PACKAGES_WITHOUT_USER_ACTION|INSTALL_PACKAGES|DELETE_PACKAGES)\b'
status=0
for apk in "$@"; do
  if found=$("$build_tools/aapt2" dump permissions "$apk" | grep -oE "$banned"); then
    echo "::error::$(basename "$apk") asks for $(echo $found): Play Protect would block it as a harmful app"
    status=1
  else
    echo "$(basename "$apk"): no permission to install or remove apps"
  fi
done
exit $status

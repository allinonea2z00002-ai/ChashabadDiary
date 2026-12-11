#!/bin/sh
# Convenience launcher. The binary gradle-wrapper.jar is not stored in this
# repository (text-only push), so this script uses a system Gradle 8.7 if
# present. GitHub Actions installs Gradle 8.7 and runs: gradle assembleDebug
# In Android Studio / AndroidIDE, let the IDE generate the wrapper, or run
# with a local Gradle 8.7:  gradle assembleDebug
if command -v gradle >/dev/null 2>&1; then
  exec gradle "$@"
fi
echo "Gradle not found. Install Gradle 8.7 or open the project in Android Studio / AndroidIDE." >&2
exit 1

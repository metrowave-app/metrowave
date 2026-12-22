#!/usr/bin/env bash
set -euo pipefail

root_dir="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
app_version="$(awk -F= '$1 == "appVersion" { print $2; exit }' "$root_dir/gradle.properties")"
if [[ ! "$app_version" =~ ^([0-9]+\.[0-9]+\.[0-9]+)(-[A-Za-z0-9][A-Za-z0-9._-]*)?$ ]]; then
  echo "Error: appVersion must use MAJOR.MINOR.PATCH with an optional alphanumeric suffix: $app_version" >&2
  exit 1
fi
version="${BASH_REMATCH[1]}"
build_number="$(awk '/^[[:space:]]*versionCode = [0-9]+$/ { print $3; exit }' "$root_dir/androidApp/build.gradle.kts" 2>/dev/null || true)"
build_number="${build_number:-$version}"

if [[ $# -eq 0 ]]; then
  printf '%s\n' "$version"
elif [[ "$1" == "--build-number" ]]; then
  printf '%s\n' "$build_number"
else
  printf '#define METROLIST_VERSION %s\n#define METROLIST_BUILD_NUMBER %s\n' "$version" "$build_number" > "$1"
fi

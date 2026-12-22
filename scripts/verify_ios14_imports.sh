#!/usr/bin/env bash
set -euo pipefail

if [[ $# != 1 ]]; then
  echo "Usage: $0 <iOS executable>" >&2
  exit 2
fi

# iOS 14 can load optional weak imports. A required backtrace_async import fails before the app starts.
xcrun nm -m -u "$1" | awk '
  /(^|[[:space:]])_backtrace_async([[:space:]]|$)/ && !/[[:space:]]weak[[:space:]]+external[[:space:]]/ {
    print "Error: the iOS executable requires _backtrace_async, which is unavailable on iOS 14." > "/dev/stderr"
    incompatible = 1
  }
  END { exit incompatible }
'

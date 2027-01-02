#!/bin/bash
# Prints the CHANGELOG.md section of one version, without surrounding blank lines.
#
#   scripts/release-notes.sh 0.0.40          for the GitHub release
#   scripts/release-notes.sh 0.0.40 --play   for Google Play: leaves out the entries that
#                                            start with "GitHub version only:"
set -eo pipefail

VERSION="$1"
PLAY="$([ "$2" = "--play" ] && echo 1 || echo 0)"
CHANGELOG="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)/CHANGELOG.md"

NOTES="$(awk -v want="## v$VERSION" -v play="$PLAY" '
  $0 == want { inside = 1; next }
  inside && /^## / { exit }
  # An entry runs until the next one, a blank line or a heading.
  inside && /^([-#]|[[:space:]]*$)/ { skip = play && /^- GitHub version only:/ }
  inside && !skip { lines[n++] = $0 }
  END {
    first = 0; last = n - 1
    while (first < n   && lines[first] ~ /^[[:space:]]*$/) first++
    while (last >= first && lines[last]  ~ /^[[:space:]]*$/) last--
    for (i = first; i <= last; i++) print lines[i]
  }
' "$CHANGELOG")"

if [ -z "$NOTES" ]; then
    echo "No '## v$VERSION' section with entries in CHANGELOG.md" >&2
    exit 1
fi
if [ "$PLAY" = 1 ] && grep -qi widevine <<< "$NOTES"; then
    echo "The Play notes for v$VERSION mention Widevine. Start that entry with \"GitHub version only:\"." >&2
    exit 1
fi
echo "$NOTES"

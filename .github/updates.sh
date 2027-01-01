#!/bin/bash
# updates.sh <repo> <apk> <address to push to>
# Puts the list of versions and the newest app on the branch "updates", as plain files. The app looks there first:
# GitHub's own list (api.github.com) answers only 60 times an hour for each internet address.
set -euo pipefail
apk=$(realpath "$2"); name=$(basename "$apk"); d=$(mktemp -d)
for i in 1 2 3 4 5 6; do   # a release that was just made can take a moment to show up
  gh api "repos/$1/releases?per_page=12" --jq '[.[] | {tag_name, name, draft, prerelease, body, assets: [.assets[] | {name, browser_download_url, size}]}]' > "$d/releases.json"
  grep -qF "/$name\"" "$d/releases.json" && break
  [ $i = 6 ] && { echo "The release with $name isn't in the list"; exit 1; }; sleep 10
done
cp "$apk" "$d/$name"
printf 'What StreamMe looks at to see if there is a new version, and the newest version itself. Made with every release by .github/updates.sh.\n' > "$d/README.md"
cd "$d"; git init -q -b updates; git add -A
git -c user.name='github-actions[bot]' -c user.email='41898282+github-actions[bot]@users.noreply.github.com' commit -qm "$name"
git push -q -f "$3" updates

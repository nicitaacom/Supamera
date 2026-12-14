#!/usr/bin/env bash
# Sign on the maintainer's machine. GitHub only receives the two public downloads.
set -euo pipefail
cd "$(dirname "$0")"
repo=nicitaacom/Supamera
revision=$(git rev-parse HEAD)

if [[ ! -s .signing/supamera.p12 || ! -s .signing/password ]]; then
    echo "The original signing identity is required to publish an update." >&2
    exit 1
fi
changes=$(git status --porcelain -- . ':(exclude,glob)**/.env.local' ':(exclude,glob)**/.env.local.*')
if [[ -n "$changes" || $(gh api "repos/$repo/git/ref/heads/production" --jq .object.sha) != "$revision" ]]; then
    echo "Commit and push the release to production before publishing." >&2
    exit 1
fi

./build-release.sh
tag=$(python3 tools/verify-release.py)
existing=$(gh api "repos/$repo/releases?per_page=100" --jq ".[] | select(.tag_name == \"$tag\") | .id")
if [[ -n "$existing" ]]; then
    echo "A release or draft for $tag already exists. Review it in GitHub Releases." >&2
    exit 1
fi

gh release create "$tag" release/Supamera.apk release/Supamera.sha256 \
    --repo "$repo" --draft --target "$revision" --title "Supamera $tag" --notes-file - <<NOTES
[Download Supamera.apk](https://github.com/$repo/releases/download/$tag/Supamera.apk) for **Android 11 or later**.

Open the APK on your phone and tap **Install** or **Update**. See the [illustrated installation guide](https://github.com/$repo#install-on-android) for help with permissions and automatic updates.

To check the download, save both files together and run \`sha256sum --check Supamera.sha256\`.
NOTES
gh workflow run publish.yml --repo "$repo" --ref production

#!/bin/bash
# Builds tundra.apk on GitHub, then publishes it as a release when the signing key is set.
set -euo pipefail
if [ -n "${SIGNING_KEY:-}" ]; then
  export TUNDRA_KEYSTORE="$RUNNER_TEMP/tundra.p12"
  printf %s "$SIGNING_KEY" | tr -d '[:space:]' | base64 -d > "$TUNDRA_KEYSTORE"
fi
gradle assembleRelease "-Pcatalog=https://raw.githubusercontent.com/$GITHUB_REPOSITORY/$DEFAULT_BRANCH/games.json"
cp app/build/outputs/apk/release/app-release.apk tundra.apk

if [ "$GITHUB_EVENT_NAME" = pull_request ] || [ "$GITHUB_REF_NAME" != "$DEFAULT_BRANCH" ]; then exit 0; fi
if [ -z "${SIGNING_KEY:-}" ]; then
  echo "::warning::No release was made: add the SIGNING_KEY secret, then run this again."
  exit 0
fi
tag="v$(sed -n "s/.*versionName '\([^']*\)'.*/\1/p" app/build.gradle)"
if gh release view "$tag" >/dev/null 2>&1; then gh release upload "$tag" tundra.apk --clobber
else gh release create "$tag" tundra.apk --target "$GITHUB_SHA" --title "Tundra $tag" --notes-file RELEASE.md
fi

#!/usr/bin/env bash
set -euo pipefail

# Phase 14.1 · PPM Android Release Build, Signature Verification & Checksum Script
# Usage: ./scripts/release.sh [--version <X.Y.Z|android-vX.Y.Z>] --expected-cert-sha256 <hex> [--out-dir <dir>]
#        ./scripts/release.sh --tag-only [--version <X.Y.Z>] [--notes <text>]
#        ./scripts/release.sh --from-tag android-vX.Y.Z [--dry-run] --expected-cert-sha256 <hex>
#
#   (no mode)  build + verify + stage the assets of a version; publishes nothing (as before).
#   --tag-only on main: tag HEAD android-vX.Y.Z (next patch unless --version), annotated with --notes,
#              push main + the tag, exit. There is no version in any file to bump: the build takes
#              it from the tag. .github/workflows/release.yml then runs --from-tag on the runner.
#   --from-tag used by CI: HEAD must be the tag's commit. Build + verify, then create the GitHub
#              Release with ppm-android-X.Y.Z.apk and its .dm files, notes = the tag's message.
#   --dry-run  with --from-tag: build + verify + stage only, publish nothing.

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ANDROID_DIR="${PPM_ANDROID_DIR:-$(cd "$SCRIPT_DIR/.." && pwd)}"
EXPECTED_CERT_SHA256="${PPM_RELEASE_CERT_SHA256:-}"
RAW_VERSION="${PPM_VERSION:-}"
OUT_DIR=""
TAG_ONLY=0
FROM_TAG=""
DRY_RUN=0
NOTES=""
REPO="${GITHUB_REPOSITORY:-oh-my-oops/ppm-android}"

die() { echo "ERROR: $*" >&2; exit 1; }

while [[ $# -gt 0 ]]; do
  case "$1" in
    --tag-only)
      TAG_ONLY=1
      shift
      ;;
    --from-tag)
      [[ $# -ge 2 && -n "$2" ]] || die "--from-tag needs a tag (android-vX.Y.Z)"
      FROM_TAG="$2"
      shift 2
      ;;
    --dry-run)
      DRY_RUN=1
      shift
      ;;
    --notes)
      [[ $# -ge 2 ]] || die "--notes needs a text"
      NOTES="$2"
      shift 2
      ;;
    --expected-cert-sha256)
      EXPECTED_CERT_SHA256="${2:-}"
      shift 2
      ;;
    --version)
      RAW_VERSION="${2:-}"
      shift 2
      ;;
    --out-dir)
      OUT_DIR="${2:-}"
      shift 2
      ;;
    *)
      echo "Unknown argument: $1" >&2
      exit 1
      ;;
  esac
done

if (( TAG_ONLY )) && [[ -n "$FROM_TAG" ]]; then die "--tag-only and --from-tag do not go together"; fi
if (( DRY_RUN )) && [[ -z "$FROM_TAG" ]]; then die "--dry-run goes with --from-tag (without it nothing is published anyway)"; fi

# ── --tag-only: tag, push, and leave the build to CI ────────────────
if (( TAG_ONLY )); then
  cd "$ANDROID_DIR"
  [[ "$(git rev-parse --abbrev-ref HEAD)" == main ]] || die "--tag-only must run on branch main"
  if [[ -n "$(git status --porcelain --untracked-files=no)" ]]; then
    git status --short --untracked-files=no
    die "Uncommitted changes: commit them first"
  fi
  LATEST_TAG="$(git tag -l 'android-v*' --sort=-v:refname | head -n 1)"
  if [[ -n "$RAW_VERSION" ]]; then
    VERSION="${RAW_VERSION#android-v}"
  else
    [[ -n "$LATEST_TAG" ]] || die "No android-v* tag yet: pass --version X.Y.Z"
    IFS=. read -r MA MI PA <<<"${LATEST_TAG#android-v}"
    VERSION="$MA.$MI.$((PA + 1))"
  fi
  [[ "$VERSION" =~ ^[0-9]+\.[0-9]+\.[0-9]+$ ]] || die "Version must be X.Y.Z (got '$VERSION')"
  TAG="android-v$VERSION"
  if [[ -n "$LATEST_TAG" && "$(printf '%s\n%s\n' "${LATEST_TAG#android-v}" "$VERSION" | sort -V | tail -n 1)" != "$VERSION" || "$TAG" == "$LATEST_TAG" ]]; then
    die "$TAG is not newer than $LATEST_TAG"
  fi
  git rev-parse -q --verify "refs/tags/$TAG" >/dev/null && die "Tag $TAG already exists"
  [[ -z "$(git ls-remote --tags origin "refs/tags/$TAG")" ]] || die "Tag $TAG already exists on origin"

  echo "==> Tagging $(git rev-parse --short HEAD) as $TAG (latest: ${LATEST_TAG:-none})..."
  git tag -a "$TAG" -m "${NOTES:-PPM Android $VERSION}"
  echo "==> Pushing main + $TAG to origin..."
  if ! git push -q origin main; then
    git tag -d "$TAG" >/dev/null
    die "Push of main failed; tag $TAG removed again"
  fi
  git push -q origin "$TAG"
  echo "==> Pushed $TAG. CI builds and publishes it:"
  echo "    https://github.com/$REPO/actions/workflows/release.yml"
  exit 0
fi

# ── --from-tag: build exactly the tagged commit ─────────────────────
if [[ -n "$FROM_TAG" ]]; then
  [[ "$FROM_TAG" =~ ^android-v[0-9]+\.[0-9]+\.[0-9]+$ ]] || die "--from-tag needs a tag android-vX.Y.Z (got '$FROM_TAG')"
  if [[ -n "$RAW_VERSION" && "${RAW_VERSION#android-v}" != "${FROM_TAG#android-v}" ]]; then
    die "--version $RAW_VERSION does not match tag $FROM_TAG"
  fi
  TAG_COMMIT="$(git -C "$ANDROID_DIR" rev-parse -q --verify "refs/tags/$FROM_TAG^{commit}" || true)"
  [[ -n "$TAG_COMMIT" ]] || die "Tag $FROM_TAG not found"
  [[ "$(git -C "$ANDROID_DIR" rev-parse HEAD)" == "$TAG_COMMIT" ]] || die "HEAD is not at tag $FROM_TAG"
  RAW_VERSION="$FROM_TAG"
  # The release key is read by Gradle from these properties (app/build.gradle.kts); without them
  # the build signs with the debug key and fails the certificate check only after a full build.
  GRADLE_PROPS="${GRADLE_USER_HOME:-$HOME/.gradle}/gradle.properties"
  if [[ -z "${ORG_GRADLE_PROJECT_ppmReleaseStoreFile:-}" ]]; then
    for key in StoreFile StorePassword KeyAlias KeyPassword; do
      grep -q "^ppmRelease$key=" "$GRADLE_PROPS" 2>/dev/null || die "ppmRelease$key missing from $GRADLE_PROPS"
    done
    STORE_FILE="$(sed -n 's/^ppmReleaseStoreFile=//p' "$GRADLE_PROPS" | tail -n 1)"
    [[ -f "$STORE_FILE" ]] || die "Release keystore named in $GRADLE_PROPS does not exist"
  fi
  if (( ! DRY_RUN )); then
    command -v gh >/dev/null || die "gh (GitHub CLI) not found"
    gh auth status >/dev/null 2>&1 || die "gh is not logged in (CI: set GH_TOKEN)"
    if gh release view "$FROM_TAG" --repo "$REPO" >/dev/null 2>&1; then
      die "GitHub Release $FROM_TAG already exists on $REPO"
    fi
  fi
fi

# A CI checkout has no local.properties (sdk.dir): point Gradle at the SDK where it is installed.
if [[ -z "${ANDROID_HOME:-}" && -z "${ANDROID_SDK_ROOT:-}" && ! -f "$ANDROID_DIR/local.properties" && -d "$HOME/Android/Sdk" ]]; then
  export ANDROID_HOME="$HOME/Android/Sdk"
fi

if [[ -z "$RAW_VERSION" ]]; then
  RAW_VERSION="$(git -C "$ANDROID_DIR" describe --exact-match --tags HEAD 2>/dev/null || true)"
fi

VERSION="${RAW_VERSION#android-v}"
if [[ ! "$VERSION" =~ ^[0-9]+\.[0-9]+\.[0-9]+$ ]]; then
  echo "ERROR: Release version must come from an android-vX.Y.Z tag or --version X.Y.Z (got '${RAW_VERSION:-<none>}')." >&2
  exit 1
fi

NORMALIZED_EXPECTED_SHA256="$(tr -d ':[:space:]' <<<"$EXPECTED_CERT_SHA256" | tr '[:upper:]' '[:lower:]')"
if [[ ! "$NORMALIZED_EXPECTED_SHA256" =~ ^[0-9a-f]{64}$ ]]; then
  echo "ERROR: --expected-cert-sha256 (or PPM_RELEASE_CERT_SHA256) is mandatory and must be a 64-character hex SHA-256 digest." >&2
  exit 1
fi

APKSIGNER_BIN="${APKSIGNER_BIN:-}"
if [[ -z "$APKSIGNER_BIN" ]]; then
  if command -v apksigner >/dev/null 2>&1; then
    APKSIGNER_BIN="$(command -v apksigner)"
  else
    SDK_ROOT="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Android/Sdk}}"
    if [[ -d "$SDK_ROOT/build-tools" ]]; then
      APKSIGNER_BIN="$(find "$SDK_ROOT/build-tools" -name apksigner | sort -V | tail -n 1 || true)"
    fi
  fi
fi

if [[ -z "$APKSIGNER_BIN" || ! -x "$APKSIGNER_BIN" ]]; then
  echo "ERROR: apksigner not found; cannot verify release APK signature." >&2
  exit 1
fi

GRADLEW_BIN="${GRADLEW_BIN:-$ANDROID_DIR/gradlew}"
echo "==> Building release APK (:app:assembleRelease -PppmVersion=$VERSION)..."
"$GRADLEW_BIN" -p "$ANDROID_DIR" :app:assembleRelease "-PppmVersion=$VERSION" --no-daemon \
  -Dkotlin.compiler.execution.strategy=in-process \
  -Dorg.gradle.workers.max=2

APK_DIR="$ANDROID_DIR/app/build/outputs/apk/release"
mapfile -t APKS < <(find "$APK_DIR" -maxdepth 2 -name "*.apk" | sort)

if [[ ${#APKS[@]} -eq 0 ]]; then
  echo "ERROR: No release APK found in $APK_DIR" >&2
  exit 1
fi

for apk in "${APKS[@]}"; do
  echo "==> Verifying APK Signature Scheme v2/v3 with $APKSIGNER_BIN: $apk"
  CERT_OUT="$("$APKSIGNER_BIN" verify --verbose --print-certs "$apk")"
  echo "$CERT_OUT"

  if grep -qiE 'CN=Android Debug|O=Android,.*CN=Android' <<<"$CERT_OUT"; then
    echo "ERROR: APK is signed with a debug certificate; refusing release." >&2
    exit 1
  fi

  NORMALIZED_CERT_OUT="$(tr -d ':' <<<"$CERT_OUT" | tr '[:upper:]' '[:lower:]')"
  if ! grep -Fq "$NORMALIZED_EXPECTED_SHA256" <<<"$NORMALIZED_CERT_OUT"; then
    echo "ERROR: APK certificate SHA-256 does not match expected $NORMALIZED_EXPECTED_SHA256" >&2
    exit 1
  fi
  echo "==> Certificate SHA-256 matches expected fingerprint."
  sha256sum "$apk" | tee "${apk}.sha256"
done

OUT_DIR="${OUT_DIR:-$ANDROID_DIR/app/build/release-assets}"
RELEASE_ASSETS_PY="${RELEASE_ASSETS_PY:-$SCRIPT_DIR/release-assets.py}"
if [[ -f "$RELEASE_ASSETS_PY" && -f "$APK_DIR/output-metadata.json" ]]; then
  echo "==> Staging release assets via release-assets.py into $OUT_DIR..."
  python3 -I "$RELEASE_ASSETS_PY" "$OUT_DIR"
  for asset in "$OUT_DIR"/*; do
    if [[ -f "$asset" && "$asset" != *.sha256 ]]; then
      (cd "$OUT_DIR" && sha256sum "$(basename "$asset")" > "$(basename "$asset").sha256")
    fi
  done
elif [[ -n "$FROM_TAG" ]]; then
  die "Cannot stage release assets ($RELEASE_ASSETS_PY or $APK_DIR/output-metadata.json missing)"
fi

echo "==> Release build and verification completed successfully for v$VERSION."

if [[ -n "$FROM_TAG" ]]; then
  # Only this version's files: --out-dir keeps earlier versions' assets between CI runs.
  shopt -s nullglob
  ASSETS=("$OUT_DIR/ppm-android-$VERSION.apk" "$OUT_DIR/ppm-android-$VERSION".api*.dm)
  shopt -u nullglob
  [[ -f "${ASSETS[0]}" ]] || die "Staged APK ppm-android-$VERSION.apk missing: the build's versionName is not $VERSION"
  (( ${#ASSETS[@]} > 1 )) || die "No Baseline Profile (.dm) staged for $VERSION"
  if (( DRY_RUN )); then
    echo "==> Dry run: not publishing. Would release $FROM_TAG on $REPO with:"
    printf '    %s\n' "${ASSETS[@]}"
    exit 0
  fi
  NOTES_FILE="$OUT_DIR/notes-$VERSION.md"
  NOTE_ARGS=(--generate-notes)
  if [[ "$(git -C "$ANDROID_DIR" cat-file -t "refs/tags/$FROM_TAG")" == tag ]]; then
    git -C "$ANDROID_DIR" tag -l --format='%(contents)' "$FROM_TAG" >"$NOTES_FILE"
    if [[ -s "$NOTES_FILE" ]]; then NOTE_ARGS=(--notes-file "$NOTES_FILE"); fi
  fi
  echo "==> Creating GitHub Release $FROM_TAG on $REPO..."
  gh release create "$FROM_TAG" "${ASSETS[@]}" --repo "$REPO" --verify-tag \
    --title "PPM Android $VERSION" "${NOTE_ARGS[@]}"
  echo "==> Released: https://github.com/$REPO/releases/tag/$FROM_TAG"
fi

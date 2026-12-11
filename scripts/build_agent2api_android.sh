#!/usr/bin/env bash
# Build the pinned independent-channel runtime. Does not read any user credentials.
set -euo pipefail
repo_root=$(cd "$(dirname "$0")/.." && pwd)
target=${MINIS_A2A_TARGET:-aarch64-linux-android}
test_only=${MINIS_A2A_TEST_ONLY:-0}
component=${MINIS_A2A_COMPONENT:-server}
case "$component" in
  server)
    package=agent2api-server
    lock_section=server
    patch_name=0001-minis-native-routing.patch
    workspace=desktop-tauri/src-tauri
    test_target=(--lib minis_)
    ;;
  web-providers)
    package=agent2api-web-providers
    lock_section=web_providers
    patch_name=0002-web-providers-chatglm-refresh.patch
    workspace=.
    test_target=(--bin "$package" minis_refresh_tests)
    ;;
  *) echo "Unsupported runtime component: $component" >&2; exit 1 ;;
esac

source_root=${MINIS_A2A_SOURCE_DIR:-"$repo_root/.native-build/$component"}
patch_file="$repo_root/native/agent2api/patches/$patch_name"
source_pin=$(python3 - "$repo_root/native/agent2api/upstream.lock.json" "$lock_section" "$patch_file" <<'PY'
import hashlib
import json
import sys
from pathlib import Path

pin = json.loads(Path(sys.argv[1]).read_text(encoding="utf-8"))
ndk = pin["ndk"]
if sys.argv[2] != "server":
    pin = pin[sys.argv[2]]
if hashlib.sha256(Path(sys.argv[3]).read_bytes()).hexdigest() != pin["patch_sha256"]:
    sys.exit("Runtime patch hash does not match upstream.lock.json")
print(pin["repository"], pin["revision"], ndk)
PY
)
read -r repository revision ndk_revision <<< "$source_pin"

if [ ! -e "$source_root/.git" ]; then
  mkdir -p "$source_root"
  git -C "$source_root" init
  git -C "$source_root" remote add origin "$repository"
  git -C "$source_root" fetch --depth 1 origin "$revision"
  git -C "$source_root" checkout --detach FETCH_HEAD
fi
if [ "$(git -C "$source_root" rev-parse HEAD)" != "$revision" ]; then
  echo "Agent2API checkout does not match native/agent2api/upstream.lock.json" >&2
  exit 1
fi
if git -C "$source_root" apply --reverse --check "$patch_file" 2>/dev/null; then
  : # This exact patch is already applied.
else
  git -C "$source_root" apply --check "$patch_file"
  git -C "$source_root" apply "$patch_file"
fi
# Compare tracked source against HEAD plus this patch using a private index.
# This also checks added patch files without staging or resetting the caller's work.
python3 - "$source_root" "$revision" "$patch_file" <<'PY'
import os
import subprocess
import sys
import tempfile
from pathlib import Path

source, revision, patch = sys.argv[1:]
git = ["git", "-C", source]

def entries(environment):
    raw = subprocess.check_output(git + ["ls-files", "--stage", "-z"], env=environment)
    return dict(record.split(b"\t", 1)[::-1] for record in raw.split(b"\0") if record)

with tempfile.TemporaryDirectory(prefix="minis-a2a-source-") as directory:
    expected = {**os.environ, "GIT_INDEX_FILE": str(Path(directory) / "index")}
    subprocess.run(git + ["read-tree", revision], env=expected, check=True)
    baseline = entries(expected)
    subprocess.run(git + ["apply", "--cached", patch], env=expected, check=True)
    allowed = entries(expected)
    staged = entries(os.environ)
    staged_dirty = any(staged.get(path) not in (baseline.get(path), allowed.get(path))
                       for path in baseline.keys() | allowed.keys() | staged.keys())
    extra = subprocess.check_output(git + ["ls-files", "--others", "--exclude-standard", "-z"], env=expected)
    subprocess.run(git + ["update-index", "--really-refresh", "-q"], env=expected,
                   stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
    changed = subprocess.run(git + ["diff-files", "--quiet"], env=expected).returncode
    if staged_dirty or changed or extra:
        sys.exit("Agent2API source contains changes beyond the pinned runtime patch")
PY
cd "$source_root/$workspace"
if [ "$test_only" = 1 ]; then
  cargo test --locked -p "$package" "${test_target[@]}"
  exit
fi
: "${ANDROID_NDK_HOME:?Set ANDROID_NDK_HOME to the Android NDK (Linux or macOS host)}"
python3 - "$ANDROID_NDK_HOME/source.properties" "$ndk_revision" <<'PY'
import re
import sys
from pathlib import Path

try:
    properties = Path(sys.argv[1]).read_text(encoding="utf-8")
except OSError:
    sys.exit("Cannot verify Android NDK source.properties")
revision = re.search(r"^Pkg\.Revision\s*=\s*(.+?)\s*$", properties, re.MULTILINE)
if not revision or revision.group(1) != sys.argv[2]:
    sys.exit("Android NDK revision does not match upstream.lock.json (expected " + sys.argv[2] + ")")
PY
case "$(uname -s)" in
  Linux) host=linux-x86_64 ;;
  Darwin) host=darwin-x86_64 ;;
  *) echo "Run this script in WSL/Linux or macOS" >&2; exit 1 ;;
esac
export PATH="$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/$host/bin:$PATH"
case "$target" in
  aarch64-linux-android) compiler=aarch64-linux-android26-clang; linker_variable=CARGO_TARGET_AARCH64_LINUX_ANDROID_LINKER ;;
  x86_64-linux-android) compiler=x86_64-linux-android26-clang; linker_variable=CARGO_TARGET_X86_64_LINUX_ANDROID_LINKER ;;
  *) echo "Unsupported Android target: $target" >&2; exit 1 ;;
esac
export "$linker_variable=$compiler"
export "CC_${target//-/_}=$compiler"
export "AR_${target//-/_}=llvm-ar"
export CARGO_PROFILE_RELEASE_LTO=false CARGO_PROFILE_RELEASE_CODEGEN_UNITS=16
export CARGO_TARGET_DIR="${CARGO_TARGET_DIR:-"$repo_root/.native-build/target"}"
cargo build --locked -p "$package" --bin "$package" --release --target "$target"
binary="$CARGO_TARGET_DIR/$target/release/$package"
"$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/$host/bin/llvm-readelf" -h "$binary"
echo "Built runtime: $binary"
# Deliberately do not overwrite an APK payload until the caller verifies tests/ABI/hash.

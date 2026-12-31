#!/data/data/com.termux/files/usr/bin/bash
# Known-good on-device build recipe for the feature_secure_settings split.
#
# This mirrors the manual Termux build that is verified to work:
#   source ~/.config/opencode/skills/termux-multisplit/local.env
#   ./gradlew --no-daemon :splits:feature_secure_settings:assembleDebug
#
# The App Build split runs this script verbatim instead of synthesizing its own
# Gradle invocation, so a small difference in the build process (init scripts,
# -P overrides, environment drift) cannot produce a failure. Splits without a
# build.sh fall back to App Build's own Gradle command.
#
# No secrets live here: export TERMUX_TEST_KEYSTORE, TERMUX_TEST_KEY_ALIAS,
# TERMUX_TEST_STORE_PASSWORD and TERMUX_TEST_KEY_PASSWORD before running
# (App Build sets these from its selected key; manual runs can source
# ~/.config/opencode/skills/termux-multisplit/local.env).
set -euo pipefail

TERMUX_PREFIX="${PREFIX:-/data/data/com.termux/files/usr}"
TERMUX_HOME="${HOME:-/data/data/com.termux/files/home}"
if [ ! -d "$TERMUX_HOME" ]; then TERMUX_HOME=/data/data/com.termux/files/home; fi

SCRIPT_DIR="$(cd "$(dirname "$0")" && pwd)"
REPO_ROOT="$(cd "$SCRIPT_DIR/../.." && pwd)"
cd "$REPO_ROOT"

# Toolchain environment, identical to the interactive Termux build shell.
# GRADLE_USER_HOME stays unset so Gradle uses $HOME/.gradle, as manual builds do.
export HOME="$TERMUX_HOME"
export PREFIX="$TERMUX_PREFIX"
export PATH="$TERMUX_PREFIX/bin:$TERMUX_HOME/android-sdk/cmdline-tools/latest/bin:$TERMUX_HOME/android-sdk/platform-tools:$TERMUX_HOME/android-sdk/build-tools/34.0.4:$TERMUX_PREFIX/bin"
export LD_LIBRARY_PATH="$TERMUX_PREFIX/lib"
export TMPDIR="$TERMUX_PREFIX/tmp"
export LANG="${LANG:-C.UTF-8}"
export TERM="${TERM:-xterm-256color}"
export ANDROID_HOME="${ANDROID_HOME:-$TERMUX_HOME/android-sdk}"
export ANDROID_SDK_ROOT="$ANDROID_HOME"
export ANDROID_USER_HOME="${ANDROID_USER_HOME:-$TERMUX_HOME/.android}"

if [ -z "${JAVA_HOME:-}" ] || [ ! -x "${JAVA_HOME:-}/bin/java" ]; then
    JAVA_HOME=""
    for jvm in "$TERMUX_PREFIX"/lib/jvm/*/; do
        if [ -x "$jvm/bin/java" ]; then
            JAVA_HOME="${jvm%/}"
            break
        fi
    done
    export JAVA_HOME
fi

exec "$TERMUX_PREFIX/bin/bash" "$REPO_ROOT/gradlew" --no-daemon :splits:feature_secure_settings:assembleDebug "$@"

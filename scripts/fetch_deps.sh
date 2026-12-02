#!/usr/bin/env bash
set -euo pipefail

echo "=== Fetching talloc-2.4.2 ==="
mkdir -p third_party
if [ ! -f third_party/talloc-2.4.2/talloc.c ]; then
    curl -fSL "https://www.samba.org/ftp/talloc/talloc-2.4.2.tar.gz" -o third_party/talloc-2.4.2.tar.gz
    tar -xzf third_party/talloc-2.4.2.tar.gz -C third_party/
fi
ls -lh third_party/talloc-2.4.2/talloc.c third_party/talloc-2.4.2/talloc.h

echo "=== Fetching JetBrains Mono fonts ==="
mkdir -p app/src/main/res/font
for variant in Regular Bold Italic BoldItalic; do
    lower=$(echo "$variant" | sed -E 's/([A-Z])/_\L\1/g; s/^_//')
    target="app/src/main/res/font/jetbrains_mono_${lower}.ttf"
    if [ ! -s "$target" ]; then
        curl -fSL "https://github.com/JetBrains/JetBrainsMono/raw/master/fonts/ttf/JetBrainsMono-${variant}.ttf" -o "$target"
    fi
done
ls -lh app/src/main/res/font/

echo "=== Checking binfmt for arm64 ==="
update-binfmts --enable qemu-aarch64 2>/dev/null || true
ls -la /proc/sys/fs/binfmt_misc/ 2>/dev/null || true
echo "FETCH_DEPS_DONE"

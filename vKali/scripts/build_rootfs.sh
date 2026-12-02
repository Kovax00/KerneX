#!/usr/bin/env bash
set -euo pipefail

# Builds genuine, pristine Debian 12 (Bookworm) rootfs archives for both amd64 (x86_64) and arm64 (arm64-v8a)
# using mmdebstrap against official deb.debian.org repositories.

PROJECT_DIR="$(pwd)"
OUT_DIR="${PROJECT_DIR}/app/src/main/assets/rootfs"
WORK_BASE="/tmp/debterm_rootfs_build"
mkdir -p "${OUT_DIR}" "${WORK_BASE}"

# Essential packages for an immediately useful, full-featured Debian 12 Linux terminal
PACKAGES=(
    apt
    apt-utils
    bash
    bash-completion
    bzip2
    ca-certificates
    coreutils
    curl
    debian-archive-keyring
    diffutils
    file
    findutils
    gawk
    gnupg
    grep
    gzip
    hostname
    htop
    iproute2
    iputils-ping
    jq
    less
    locales
    nano
    ncurses-bin
    ncurses-term
    netcat-openbsd
    passwd
    procps
    sed
    tar
    tree
    unzip
    util-linux
    vim-tiny
    wget
    xz-utils
    zip
)
INCLUDE_LIST=$(IFS=,; echo "${PACKAGES[*]}")

build_arch() {
    local DEB_ARCH="$1"
    local ANDROID_ABI="$2"
    local ROOTFS_DIR="${WORK_BASE}/debian-${DEB_ARCH}"
    local OUT_FILE="${OUT_DIR}/debian-bookworm-${ANDROID_ABI}.tar.xz"

    echo "============================================================"
    echo "Building Debian 12 (Bookworm) rootfs for ${DEB_ARCH} (${ANDROID_ABI})"
    echo "============================================================"

    rm -rf "${ROOTFS_DIR}"
    mkdir -p "${ROOTFS_DIR}"

    mmdebstrap \
        --variant=minbase \
        --architectures="${DEB_ARCH}" \
        --include="${INCLUDE_LIST}" \
        --components="main,contrib,non-free,non-free-firmware" \
        bookworm \
        "${ROOTFS_DIR}" \
        "http://deb.debian.org/debian"

    # Configure APT sources for full Debian 12 Bookworm (main, updates, security)
    cat > "${ROOTFS_DIR}/etc/apt/sources.list" << 'EOF'
deb https://deb.debian.org/debian bookworm main contrib non-free non-free-firmware
deb https://deb.debian.org/debian bookworm-updates main contrib non-free non-free-firmware
deb https://security.debian.org/debian-security bookworm-security main contrib non-free non-free-firmware
EOF

    # Critical PRoot compatibility: disable _apt sandbox user drop + speed up dpkg on mobile flash
    mkdir -p "${ROOTFS_DIR}/etc/apt/apt.conf.d" "${ROOTFS_DIR}/etc/dpkg/dpkg.cfg.d"
    cat > "${ROOTFS_DIR}/etc/apt/apt.conf.d/99debterm" << 'EOF'
APT::Sandbox::User "root";
Acquire::Languages "none";
EOF
    cat > "${ROOTFS_DIR}/etc/dpkg/dpkg.cfg.d/99debterm" << 'EOF'
force-unsafe-io
EOF

    # Hostname, hosts, resolv.conf defaults (resolv.conf is also dynamically synced on every launch)
    echo "debterm" > "${ROOTFS_DIR}/etc/hostname"
    cat > "${ROOTFS_DIR}/etc/hosts" << 'EOF'
127.0.0.1 localhost debterm
::1       localhost ip6-localhost ip6-loopback debterm
EOF
    cat > "${ROOTFS_DIR}/etc/resolv.conf" << 'EOF'
nameserver 1.1.1.1
nameserver 8.8.8.8
nameserver 9.9.9.9
EOF

    # Configure UTF-8 locales cleanly so bash/python/apt never emit locale warnings
    if [ -f "${ROOTFS_DIR}/etc/locale.gen" ]; then
        sed -i 's/^# *en_US.UTF-8 UTF-8/en_US.UTF-8 UTF-8/' "${ROOTFS_DIR}/etc/locale.gen"
        sed -i 's/^# *es_ES.UTF-8 UTF-8/es_ES.UTF-8 UTF-8/' "${ROOTFS_DIR}/etc/locale.gen"
    fi
    chroot "${ROOTFS_DIR}" /usr/sbin/locale-gen 2>/dev/null || true
    cat > "${ROOTFS_DIR}/etc/default/locale" << 'EOF'
LANG=C.UTF-8
LC_ALL=C.UTF-8
EOF

    # Create standard directories and mount points
    mkdir -p "${ROOTFS_DIR}/root" "${ROOTFS_DIR}/home" "${ROOTFS_DIR}/sdcard" "${ROOTFS_DIR}/mnt/sdcard" "${ROOTFS_DIR}/tmp" "${ROOTFS_DIR}/var/tmp" "${ROOTFS_DIR}/usr/local/bin"
    chmod 1777 "${ROOTFS_DIR}/tmp" "${ROOTFS_DIR}/var/tmp"

    # Rich, polished /root/.bashrc with OSC 0 title updates, colors, aliases, and bash-completion
    cat > "${ROOTFS_DIR}/root/.bashrc" << 'EOF'
# ~/.bashrc: DebTerm Debian GNU/Linux configuration
case $- in
    *i*) ;;
      *) return;;
esac

export LANG=C.UTF-8
export LC_ALL=C.UTF-8
export TERM="${TERM:-xterm-256color}"
export COLORTERM="truecolor"
export EDITOR="nano"
export PAGER="less -R"
export PATH="/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin"

# History settings
HISTCONTROL=ignoreboth
HISTSIZE=2000
HISTFILESIZE=5000
shopt -s histappend checkwinsize

# Enable color support for ls, grep, diff
if [ -x /usr/bin/dircolors ]; then
    eval "$(dircolors -b)"
    alias ls='ls --color=auto'
    alias grep='grep --color=auto'
    alias fgrep='fgrep --color=auto'
    alias egrep='egrep --color=auto'
    alias diff='diff --color=auto'
fi

# Handy aliases
alias ll='ls -alFh'
alias la='ls -A'
alias l='ls -CF'
alias cls='clear'
alias ..='cd ..'
alias ...='cd ../..'
alias update='apt update && apt upgrade -y'
alias sdcard='cd /sdcard'
alias ports='ss -tulnp 2>/dev/null || netstat -tulnp 2>/dev/null'
alias myip='ip -br -c a'

# Dynamic terminal tab title (OSC 0) + crisp Debian prompt
PROMPT_COMMAND='printf "\033]0;%s@debian: %s\007" "${USER:-root}" "${PWD/#$HOME/~}"'
PS1='\[\033[01;31m\]\u\[\033[00m\]@\[\033[01;36m\]debian\[\033[00m\]:\[\033[01;34m\]\w\[\033[00m\]\[\033[01;33m\]\$\[\033[00m\] '

# Enable programmable completion
if ! shopt -oq posix; then
    if [ -f /usr/share/bash-completion/bash_completion ]; then
        . /usr/share/bash-completion/bash_completion
    elif [ -f /etc/bash_completion ]; then
        . /etc/bash_completion
    fi
fi

# Show compact DebTerm welcome banner once per interactive shell
if [ -z "${DEBTERM_BANNER_SHOWN:-}" ] && [ -x /usr/local/bin/debterm-banner ]; then
    export DEBTERM_BANNER_SHOWN=1
    /usr/local/bin/debterm-banner
fi
EOF

    cat > "${ROOTFS_DIR}/root/.profile" << 'EOF'
if [ -n "$BASH_VERSION" ]; then
    if [ -f "$HOME/.bashrc" ]; then
        . "$HOME/.bashrc"
    fi
fi
EOF

    # Clean caches & unnecessary docs to keep APK lean while retaining man-free fast Debian
    rm -rf "${ROOTFS_DIR}/var/lib/apt/lists/"* \
           "${ROOTFS_DIR}/var/cache/apt/archives/"*.deb \
           "${ROOTFS_DIR}/var/cache/apt/archives/partial/"* \
           "${ROOTFS_DIR}/var/cache/apt/"*.bin \
           "${ROOTFS_DIR}/tmp/"* \
           "${ROOTFS_DIR}/usr/share/doc/"* \
           "${ROOTFS_DIR}/usr/share/man/"* \
           "${ROOTFS_DIR}/usr/share/info/"* \
           "${ROOTFS_DIR}/dev/"*

    # Verify essential binaries exist inside rootfs before archiving
    test -x "${ROOTFS_DIR}/bin/bash" || test -x "${ROOTFS_DIR}/usr/bin/bash"
    test -x "${ROOTFS_DIR}/usr/bin/apt"
    test -x "${ROOTFS_DIR}/usr/bin/dpkg"
    test -f "${ROOTFS_DIR}/etc/os-release"

    echo "Compressing ${OUT_FILE}..."
    # Package with GNU tar (no device nodes, clean relative paths, preserved symlinks/modes)
    tar -C "${ROOTFS_DIR}" --numeric-owner -cf - . | xz -T0 -6 > "${OUT_FILE}"

    ls -lh "${OUT_FILE}"
    sha256sum "${OUT_FILE}" > "${OUT_FILE}.sha256"
    cat "${OUT_FILE}.sha256"
    rm -rf "${ROOTFS_DIR}"
}

build_arch "amd64" "x86_64"
build_arch "arm64" "arm64-v8a"

echo "ALL_ROOTFS_BUILT_SUCCESSFULLY"

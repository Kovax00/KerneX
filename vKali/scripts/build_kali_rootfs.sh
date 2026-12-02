#!/usr/bin/env bash
set -euo pipefail

# Builds genuine, pristine Kali Linux (kali-rolling) Power RootFS archives for amd64 (x86_64) and arm64 (arm64-v8a)
# pre-loaded with fastfetch, neofetch, git, python3, tmux, fzf, ripgrep, bat, fd, nmap, tcpdump, gobuster, whatweb, etc.

PROJECT_DIR="$(pwd)"
OUT_DIR="${PROJECT_DIR}/app/src/main/assets/rootfs"
WORK_BASE="/tmp/kaliterm_rootfs_build"
KEYRING="/tmp/kali-archive-keyring.gpg"
mkdir -p "${OUT_DIR}" "${WORK_BASE}"

if [ ! -s "${KEYRING}" ]; then
    curl -fsSL "https://archive.kali.org/archive-keyring.gpg" -o "${KEYRING}"
fi

# Fetch portable neofetch script from Debian Bookworm if not cached yet
if [ ! -s /tmp/neofetch_portable.sh ]; then
    curl -fsSL "https://raw.githubusercontent.com/dylanaraps/neofetch/master/neofetch" -o /tmp/neofetch_portable.sh
    chmod 755 /tmp/neofetch_portable.sh
fi

PACKAGES=(
    apt
    apt-utils
    bash
    bash-completion
    bat
    bc
    bind9-dnsutils
    bzip2
    ca-certificates
    cmatrix
    coreutils
    curl
    diffutils
    fastfetch
    fd-find
    file
    findutils
    fzf
    gawk
    git
    gnupg
    gobuster
    grep
    gzip
    hostname
    htop
    iproute2
    iputils-ping
    jq
    kali-archive-keyring
    less
    locales
    lsof
    nano
    ncdu
    ncurses-bin
    ncurses-term
    net-tools
    netcat-openbsd
    nmap
    openssh-client
    passwd
    procps
    psmisc
    python3
    ripgrep
    rsync
    sed
    sqlite3
    tar
    tcpdump
    tmux
    traceroute
    tree
    unzip
    util-linux
    vim-tiny
    wget
    whatweb
    whois
    xxd
    xz-utils
    zip
)
INCLUDE_LIST=$(IFS=,; echo "${PACKAGES[*]}")

build_arch() {
    local DEB_ARCH="$1"
    local ANDROID_ABI="$2"
    local ROOTFS_DIR="${WORK_BASE}/kali-${DEB_ARCH}"
    local OUT_FILE="${OUT_DIR}/kali-rolling-${ANDROID_ABI}.tar.xz"

    echo "============================================================"
    echo "Building Kali Linux (kali-rolling) Power RootFS for ${DEB_ARCH} (${ANDROID_ABI})"
    echo "============================================================"

    rm -rf "${ROOTFS_DIR}"
    mkdir -p "${ROOTFS_DIR}"

    mmdebstrap \
        --variant=minbase \
        --architectures="${DEB_ARCH}" \
        --keyring="${KEYRING}" \
        --include="${INCLUDE_LIST}" \
        --components="main,contrib,non-free,non-free-firmware" \
        kali-rolling \
        "${ROOTFS_DIR}" \
        "http://http.kali.org/kali"

    cat > "${ROOTFS_DIR}/etc/apt/sources.list" << 'EOF'
deb https://http.kali.org/kali kali-rolling main contrib non-free non-free-firmware
EOF

    mkdir -p "${ROOTFS_DIR}/usr/share/keyrings"
    cp -f "${KEYRING}" "${ROOTFS_DIR}/usr/share/keyrings/kali-archive-keyring.gpg"

    mkdir -p "${ROOTFS_DIR}/etc/apt/apt.conf.d" "${ROOTFS_DIR}/etc/dpkg/dpkg.cfg.d"
    cat > "${ROOTFS_DIR}/etc/apt/apt.conf.d/99kaliterm" << 'EOF'
APT::Sandbox::User "root";
Acquire::Languages "none";
EOF
    cat > "${ROOTFS_DIR}/etc/dpkg/dpkg.cfg.d/99kaliterm" << 'EOF'
force-unsafe-io
EOF

    echo "kali" > "${ROOTFS_DIR}/etc/hostname"
    cat > "${ROOTFS_DIR}/etc/hosts" << 'EOF'
127.0.0.1 localhost kali
::1       localhost ip6-localhost ip6-loopback kali
EOF
    cat > "${ROOTFS_DIR}/etc/resolv.conf" << 'EOF'
nameserver 1.1.1.1
nameserver 8.8.8.8
nameserver 9.9.9.9
EOF

    if [ -f "${ROOTFS_DIR}/etc/locale.gen" ]; then
        sed -i 's/^# *en_US.UTF-8 UTF-8/en_US.UTF-8 UTF-8/' "${ROOTFS_DIR}/etc/locale.gen"
        sed -i 's/^# *es_ES.UTF-8 UTF-8/es_ES.UTF-8 UTF-8/' "${ROOTFS_DIR}/etc/locale.gen"
    fi
    chroot "${ROOTFS_DIR}" /usr/sbin/locale-gen 2>/dev/null || true
    cat > "${ROOTFS_DIR}/etc/default/locale" << 'EOF'
LANG=C.UTF-8
LC_ALL=C.UTF-8
EOF

    mkdir -p "${ROOTFS_DIR}/root" "${ROOTFS_DIR}/home" "${ROOTFS_DIR}/sdcard" "${ROOTFS_DIR}/mnt/sdcard" "${ROOTFS_DIR}/tmp" "${ROOTFS_DIR}/var/tmp" "${ROOTFS_DIR}/usr/local/bin"
    chmod 1777 "${ROOTFS_DIR}/tmp" "${ROOTFS_DIR}/var/tmp"

    # Install genuine neofetch script + friendly bat/fd symlinks
    cp -f /tmp/neofetch_portable.sh "${ROOTFS_DIR}/usr/local/bin/neofetch"
    chmod 755 "${ROOTFS_DIR}/usr/local/bin/neofetch"
    [ -x "${ROOTFS_DIR}/usr/bin/batcat" ] && ln -sf /usr/bin/batcat "${ROOTFS_DIR}/usr/local/bin/bat"
    [ -x "${ROOTFS_DIR}/usr/bin/fdfind" ] && ln -sf /usr/bin/fdfind "${ROOTFS_DIR}/usr/local/bin/fd"

    cat > "${ROOTFS_DIR}/root/.bashrc" << 'EOF'
# ~/.bashrc: KaliTerm Kali GNU/Linux Rolling configuration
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
export DISPLAY="${DISPLAY:-:0}"
export GEMINI_FORCE_FILE_STORAGE=true
export PATH="/root/.local/bin:/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin"

HISTCONTROL=ignoreboth
HISTSIZE=2000
HISTFILESIZE=5000
shopt -s histappend checkwinsize

if [ -x /usr/bin/dircolors ]; then
    eval "$(dircolors -b)"
    alias ls='ls --color=auto'
    alias grep='grep --color=auto'
    alias fgrep='fgrep --color=auto'
    alias egrep='egrep --color=auto'
    alias diff='diff --color=auto'
fi

alias ll='ls -alFh'
alias la='ls -A'
alias l='ls -CF'
alias cls='clear'
alias ..='cd ..'
alias ...='cd ../..'
alias update='apt update && apt full-upgrade -y'
alias sdcard='cd /sdcard'
alias ports='ss -tulnp 2>/dev/null || netstat -tulnp 2>/dev/null'
alias myip='ip -br -c a'
alias scan-local='nmap -sn'

PROMPT_COMMAND='printf "\033]0;%s@kali: %s\007" "${USER:-root}" "${PWD/#$HOME/~}"'
PS1='\[\033[01;34m\]┌──(\[\033[01;36m\]\u@kali\[\033[01;34m\])-[\[\033[01;37m\]\w\[\033[01;34m\]]\n└─\[\033[01;36m\]\$\[\033[00m\] '

if ! shopt -oq posix; then
    if [ -f /usr/share/bash-completion/bash_completion ]; then
        . /usr/share/bash-completion/bash_completion
    elif [ -f /etc/bash_completion ]; then
        . /etc/bash_completion
    fi
fi

if [ -f /root/.kaliterm_ai_env ]; then
    . /root/.kaliterm_ai_env
fi

if [ -z "${KALITERM_BANNER_SHOWN:-}" ] && [ -x /usr/local/bin/kaliterm-banner ]; then
    export KALITERM_BANNER_SHOWN=1
    /usr/local/bin/kaliterm-banner
fi
EOF

    cat > "${ROOTFS_DIR}/root/.profile" << 'EOF'
if [ -n "$BASH_VERSION" ]; then
    if [ -f "$HOME/.bashrc" ]; then
        . "$HOME/.bashrc"
    fi
fi
EOF

    rm -rf "${ROOTFS_DIR}/var/lib/apt/lists/"* \
           "${ROOTFS_DIR}/var/cache/apt/archives/"*.deb \
           "${ROOTFS_DIR}/var/cache/apt/archives/partial/"* \
           "${ROOTFS_DIR}/var/cache/apt/"*.bin \
           "${ROOTFS_DIR}/tmp/"* \
           "${ROOTFS_DIR}/usr/share/doc/"* \
           "${ROOTFS_DIR}/usr/share/man/"* \
           "${ROOTFS_DIR}/usr/share/info/"* \
           "${ROOTFS_DIR}/dev/"*

    test -x "${ROOTFS_DIR}/bin/bash" || test -x "${ROOTFS_DIR}/usr/bin/bash"
    test -x "${ROOTFS_DIR}/usr/bin/apt"
    test -x "${ROOTFS_DIR}/usr/bin/fastfetch"
    test -x "${ROOTFS_DIR}/usr/local/bin/neofetch"
    test -x "${ROOTFS_DIR}/usr/bin/git"
    test -x "${ROOTFS_DIR}/usr/bin/python3"
    test -x "${ROOTFS_DIR}/usr/bin/tmux"
    test -x "${ROOTFS_DIR}/usr/bin/nmap"
    test -x "${ROOTFS_DIR}/usr/bin/gobuster"
    grep -qi "kali" "${ROOTFS_DIR}/etc/os-release"

    echo "Compressing ${OUT_FILE}..."
    tar -C "${ROOTFS_DIR}" --numeric-owner -cf - . | xz -T0 -6 > "${OUT_FILE}"
    ls -lh "${OUT_FILE}"
    sha256sum "${OUT_FILE}" > "${OUT_FILE}.sha256"
    cat "${OUT_FILE}.sha256"
    rm -rf "${ROOTFS_DIR}"
}

build_arch "amd64" "x86_64"
build_arch "arm64" "arm64-v8a"
echo "ALL_KALI_POWER_ROOTFS_BUILT"

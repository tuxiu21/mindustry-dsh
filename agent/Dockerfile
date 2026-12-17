ARG BASE=eclipse-temurin:21-jdk
FROM ${BASE} AS tools
ARG APT_MIRROR
ARG NODE_DIST=https://nodejs.org/dist
ARG NPM_REGISTRY=https://registry.npmjs.org/
ENV LANG=C.UTF-8
RUN set -eux; \
    arch="$(dpkg --print-architecture)"; \
    case "$arch" in \
    arm64) mirror=https://ports.ubuntu.com/ubuntu-ports; node=arm64; sum=6e51a2ada00f0011cc266f65d98922b403d7ad88f809ca2aa615a5fe1ce6e86c;; \
    amd64) mirror=https://archive.ubuntu.com/ubuntu; node=x64; sum=4f2b175a6d53a5c617a80dba2676238a0688cef28c6da4eba35c7d844e66fcfb;; \
    *) exit 1;; esac; \
    sed -i "s|^URIs: .*|URIs: ${APT_MIRROR:-$mirror}/|" /etc/apt/sources.list.d/ubuntu.sources; \
    apt-get -o Acquire::Retries=3 update; \
    DEBIAN_FRONTEND=noninteractive apt-get install -y --no-install-recommends \
    bash ca-certificates curl wget git openssh-client unzip zip xz-utils jq ripgrep less \
    build-essential cmake pkg-config python3 python3-pip python3-venv python3-dev \
    procps psmisc tmux vim-tiny iproute2 dnsutils netcat-openbsd socat; \
    rm -rf /var/lib/apt/lists/*; \
    curl --retry 4 -fsSL "$NODE_DIST/v24.22.3/node-v24.22.3-linux-$node.tar.xz" -o /tmp/node.tar.xz; \
    echo "$sum  /tmp/node.tar.xz" | sha256sum -c -; \
    tar -xJf /tmp/node.tar.xz -C /usr/local --strip-components=1; rm /tmp/node.tar.xz
RUN npm install -g --no-audit --no-fund --registry="$NPM_REGISTRY" @deepseek-ai/dsh@0.3.0-rc.3 pnpm@11.28.5 \
    && npm cache clean --force && node -p "require('/usr/local/lib/node_modules/@deepseek-ai/dsh/package.json').version"

FROM tools AS agent
COPY .cache/source.tar.gz /opt/source.tar.gz
RUN echo "a26bddb80f3f6350b77ebd2181eead5ed8ed0ee9785f67be7e61f14216ea11e2  /opt/source.tar.gz" | sha256sum -c - \
    && install -d -o ubuntu -g ubuntu /workspace /home/ubuntu/.dsh
COPY server/src/ /opt/overlay/server/src/
COPY agent/start agent/profile.mjs /opt/
USER 1000:1000
WORKDIR /workspace
ENV HOME=/home/ubuntu DSH_HOME=/home/ubuntu/.dsh DSH_PERMISSION_MODE=danger-full-access \
    DSH_TELEMETRY_DISABLED=1 GRADLE_OPTS="-Dorg.gradle.workers.max=2 -Dorg.gradle.daemon=false" \
    PATH="/home/ubuntu/.local/bin:${PATH}"
ENTRYPOINT ["/opt/start"]

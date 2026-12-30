
FROM jenkins/inbound-agent:jdk25

USER root

ENV DEBIAN_FRONTEND=noninteractive

# Install prerequisites
RUN apt-get update \
    && apt-get install -y --no-install-recommends \
        ca-certificates \
        curl \
        gnupg \
        tar \
        gzip \
        unzip \
    && install -d -m 0755 /etc/apt/keyrings \
    && curl -fsSL https://deb.nodesource.com/gpgkey/nodesource-repo.gpg.key \
        | gpg --dearmor -o /etc/apt/keyrings/nodesource.gpg \
    && chmod 0644 /etc/apt/keyrings/nodesource.gpg \
    && echo "deb [signed-by=/etc/apt/keyrings/nodesource.gpg] https://deb.nodesource.com/node_22.x nodistro main" \
        > /etc/apt/sources.list.d/nodesource.list \
    && apt-get update \
    && apt-get install -y --no-install-recommends \
        maven \
        nodejs \
    && apt-get clean \
    && rm -rf /var/lib/apt/lists/*

# Verify the required M2 toolchain
RUN java -version \
    && mvn -version \
    && node --version \
    && npm --version \
    && git --version

# Return to the official non-root Jenkins agent user
USER jenkins

#!/bin/bash
# Installs what the Qt libraries, the tests and the native image need. Runs in the builder, as root.
set -euo pipefail

export DEBIAN_FRONTEND=noninteractive
apt-get update -qq
apt-get install -y -qq --no-install-recommends ca-certificates curl git cmake ninja-build g++ \
    make libfontconfig1-dev libfreetype-dev libglib2.0-0 xz-utils zlib1g-dev > /tmp/apt.log 2>&1 ||
    { tail -20 /tmp/apt.log; exit 1; }
mkdir -p /opt/graalvm
# The release that the Windows build uses. An older one compiles the Vector API to slow code on
# x86-64.
processor=$(uname -m | sed 's/x86_64/x64/')
graalvm_url=https://gds.oracle.com/download/graal/25i4/archive
curl -sSfL "$graalvm_url/graalvm-jdk-25i4-25.0.4.1.1_linux-${processor}_bin.tar.gz" |
    tar xz -C /opt/graalvm --strip-components=1
echo JAVA_HOME=/opt/graalvm >> /etc/environment
/opt/graalvm/bin/java -version 2>&1 | head -1
echo "builder is ready"

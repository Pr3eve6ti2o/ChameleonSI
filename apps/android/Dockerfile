# Debug build for the ChameleonSI Android wallet.
# Supplied 2026-12-24 during the ChameleonSI repo merge (F5 practice
# artefact). Builds the arm64 + universal debug APKs; there is no
# in-tree keystore, so the container's local AGP debug key signs
# them (test-only, not update-compatible with other machines'
# debug builds). Release signing stays owner-held and out of tree.
# Usage (from apps/android): docker build -t chameleonsi-android .
# Base image pinned by digest (resolved 2027-01-01); update the
# digest deliberately, never float on the mutable tag alone.
FROM eclipse-temurin:17-jdk-jammy@sha256:163b4478e9f04b27dfa6e0c598fe27727b7bf79b75acd2638cff9d264c258735

ARG CMDTOOLS=https://dl.google.com/android/repository/commandlinetools-linux-11076708_latest.zip
ENV ANDROID_HOME=/opt/android-sdk
ENV PATH=$ANDROID_HOME/cmdline-tools/latest/bin:$ANDROID_HOME/platform-tools:$PATH

RUN apt-get update && apt-get install -y --no-install-recommends curl unzip \
    && rm -rf /var/lib/apt/lists/* \
    && mkdir -p $ANDROID_HOME/cmdline-tools \
    && curl -fsSL -o /tmp/cmdtools.zip $CMDTOOLS \
    && unzip -q /tmp/cmdtools.zip -d /tmp/cmdtools \
    && mv /tmp/cmdtools/cmdline-tools $ANDROID_HOME/cmdline-tools/latest \
    && yes | sdkmanager --licenses > /dev/null \
    && sdkmanager 'platform-tools' 'platforms;android-36' 'build-tools;36.0.0'

WORKDIR /src
COPY . .
RUN ./gradlew :app:assembleDebug --console=plain

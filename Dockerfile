# FileApex backup node. It joins a LAN cluster by listening for another
# device's pairing broadcast. It does not create a QR code or its own code.
#
#   docker build --platform linux/amd64 -t fileapex/fileapex-daemon:latest .
#
# Received files land in /app/data/inbox on the mounted data volume. Other
# devices must be able to reach the address this container advertises.
# FILEAPEX_NAME, FILEAPEX_PORT, FILEAPEX_INBOX, FILEAPEX_ADVERTISE_IP, and
# FILEAPEX_PIN, and FILEAPEX_TLS_PORT (default: the file port + 1) override defaults.
# On Unraid the container listens automatically. A real terminal shows the menu
# on other hosts. --join listens immediately. --setup reopens the menu
# (choice 4 resets), including on Unraid.
# --tailscale (or --ts) adds Tailscale after a local join. --reset clears the
# cluster and Tailscale setup and keeps the device id.

# Stage 1: Build the Go binary
# The Go toolchain runs on the machine that builds the image (native speed, no emulation) and compiles for the image's platform
FROM --platform=$BUILDPLATFORM golang:1.27-alpine@sha256:70bd7ddea8b6cbe5d6943cde279d6b67feb10cc924fb9100d1d8757c1575b280 AS builder
ARG TARGETOS=linux
ARG TARGETARCH=amd64
WORKDIR /app

# Dependencies first: this layer is reused until go.mod or go.sum change, so a source or version change does not download them again
COPY native/tsnet/go.mod native/tsnet/go.sum ./
RUN go mod download

# Copy the entire native/tsnet folder (which includes go.mod and the daemon subdirectory)
COPY native/tsnet/ ./
# The app version (name and code) shown in Device Details comes from version.md
COPY version.md /app/version.md

# Change into the daemon folder where main.go lives and build
WORKDIR /app/daemon
RUN VNAME=$(sed -n 's/^name=//p' /app/version.md | tr -d '\r') && VCODE=$(sed -n 's/^code=//p' /app/version.md | tr -d '\r') && \
    CGO_ENABLED=0 GOOS=${TARGETOS} GOARCH=${TARGETARCH} go build -ldflags "-X main.appVersionName=${VNAME} -X main.appVersionCode=${VCODE}" -o /app/fileapex-daemon .

# Stage 2: Runtime Image
FROM alpine:3.24.4@sha256:f59abe656b692d901e184be3445e084786602108599d2a51d229c0f5a48c71bf
WORKDIR /app

RUN apk --no-cache add ca-certificates

# Copy the compiled daemon binary from Stage 1
COPY --from=builder /app/fileapex-daemon /app/fileapex-daemon

# The daemon starts as root only to hand an existing volume to the fileapex account (uid 10001), or to keep the owner a
# folder already has, and then drops root before it reads any state. FILEAPEX_RUN_AS_ROOT=1 keeps it as root.
# Both base images are fixed by digest; to update one, pull the new tag, read its digest and replace the value here.
RUN addgroup -g 10001 -S fileapex && adduser -u 10001 -S -G fileapex -h /app/data -H -s /sbin/nologin fileapex

# Cluster identity, roster, and received backups live on this volume.
RUN mkdir -p /app/data/inbox && chown -R 10001:10001 /app/data
VOLUME [ "/app/data" ]
ENV FILEAPEX_DATA=/app/data
EXPOSE 27080/tcp
EXPOSE 27081/tcp
EXPOSE 8080/tcp
EXPOSE 8081/tcp
EXPOSE 8888/udp
EXPOSE 8891/udp

# Configure entrypoint so flags can be passed natively
ENTRYPOINT ["/app/fileapex-daemon"]
CMD []
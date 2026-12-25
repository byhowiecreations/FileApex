#!/bin/bash
# Builds the FileApex daemon image (linux/amd64) and pushes it to Docker Hub.
# Usage: publish-docker.sh [-build | -push]
#   -build   Only build. The image stays on this computer and no login is needed.
#   -push    Only push the image that was built before.
# scripts/build-fileapex.sh -docker runs this and starts Docker first.
# The login lives in its own folder (~/.docker-fileapex), because the macOS keychain holds only one Docker Hub login.
set -euo pipefail

ACCOUNT="fileapex"
IMAGE="fileapex/fileapex-daemon:latest"
PROJECT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/../../.." && pwd)"

build=1; push=1
case "${1:-}" in
    "") ;;
    -build) push=0 ;;
    -push) build=0 ;;
    *) echo "Unknown option $1. Usage: $0 [-build | -push]" >&2; exit 2 ;;
esac

export DOCKER_CONFIG="${DOCKER_CONFIG_FILEAPEX:-$HOME/.docker-fileapex}"
mkdir -p -m 700 "$DOCKER_CONFIG"
if [[ ! -f "$DOCKER_CONFIG/config.json" ]]; then
    printf '{}\n' >"$DOCKER_CONFIG/config.json"
    chmod 600 "$DOCKER_CONFIG/config.json"
fi
if [[ -d "$HOME/.docker/cli-plugins" && ! -e "$DOCKER_CONFIG/cli-plugins" ]]; then
    ln -s "$HOME/.docker/cli-plugins" "$DOCKER_CONFIG/cli-plugins"
fi
if [[ -z "${DOCKER_HOST:-}" && -S "$HOME/.docker/run/docker.sock" ]]; then
    export DOCKER_HOST="unix://$HOME/.docker/run/docker.sock"
fi

# Exit 0 when DOCKER_CONFIG already holds an inline Docker Hub login for the given user.
login_present() {
    python3 - "$DOCKER_CONFIG/config.json" "$1" <<'PY'
import base64, json, sys
path, expected = sys.argv[1], sys.argv[2]
server = "https://index.docker.io/v1/"
try:
    cfg = json.load(open(path))
except (OSError, json.JSONDecodeError):
    cfg = {}
if cfg.get("credsStore") or cfg.get("credHelpers"):
    sys.exit(10)
auth = ((cfg.get("auths") or {}).get(server) or {}).get("auth")
if not auth:
    sys.exit(10)
try:
    user = base64.b64decode(auth).split(b":", 1)[0].decode()
except (ValueError, UnicodeDecodeError):
    sys.exit(10)
sys.exit(0 if user == expected else 10)
PY
}

# Drops the shared keychain helper so docker login writes into this config only.
login_prepare() {
    python3 - "$DOCKER_CONFIG/config.json" <<'PY'
import json, os, sys
path = sys.argv[1]
cfg = {}
if os.path.exists(path):
    with open(path) as fh:
        cfg = json.load(fh)
cfg.pop("credsStore", None)
cfg.pop("credHelpers", None)
auths = cfg.get("auths") or {}
auths.pop("https://index.docker.io/v1/", None)
if auths:
    cfg["auths"] = auths
else:
    cfg.pop("auths", None)
with open(path, "w") as fh:
    json.dump(cfg, fh, indent=2)
    fh.write("\n")
os.chmod(path, 0o600)
PY
}

# Copies the login docker just stored in the keychain into this config and stops using the keychain.
login_isolate() {
    python3 - "$DOCKER_CONFIG/config.json" "$1" <<'PY'
import base64, json, os, subprocess, sys
path, expected = sys.argv[1], sys.argv[2]
server = "https://index.docker.io/v1/"

def from_helper(name):
    proc = subprocess.run([name, "get"], input=server + "\n", text=True, capture_output=True)
    if proc.returncode != 0 or not proc.stdout.strip():
        return None
    return json.loads(proc.stdout)

cfg = {}
if os.path.exists(path):
    with open(path) as fh:
        cfg = json.load(fh)
inline = ((cfg.get("auths") or {}).get(server) or {}).get("auth")
if inline and not cfg.get("credsStore") and not cfg.get("credHelpers"):
    decoded = base64.b64decode(inline).split(b":", 1)
    user, secret = decoded[0].decode(), decoded[1].decode()
else:
    payload = from_helper("docker-credential-osxkeychain") or from_helper("docker-credential-desktop")
    if not payload:
        sys.exit("Docker login did not store a Docker Hub credential.")
    user = payload.get("Username") or ""
    secret = payload.get("Secret") or ""
if user != expected or not secret:
    sys.exit(f"Docker Hub credential is for {user!r}; expected {expected!r}.")
cfg.pop("credsStore", None)
cfg.pop("credHelpers", None)
cfg.setdefault("auths", {})[server] = {
    "auth": base64.b64encode(f"{user}:{secret}".encode()).decode()
}
with open(path, "w") as fh:
    json.dump(cfg, fh, indent=2)
    fh.write("\n")
os.chmod(path, 0o600)
print(f"Saved {user} in {path}")
PY
}

if ((push)) && ! login_present "$ACCOUNT"; then
    # Checked before the config is changed: without a terminal nobody can type the password.
    if [[ ! -t 0 ]]; then
        echo "No saved Docker Hub login for ${ACCOUNT}. Run this once in Terminal to log in: scripts/build-fileapex.sh -docker" >&2
        exit 1
    fi
    echo "Docker Hub login for ${ACCOUNT} (stored only in ${DOCKER_CONFIG})."
    echo "Enter the ${ACCOUNT} password or a Read/Write/Delete access token."
    login_prepare
    docker login -u "$ACCOUNT"
    login_isolate "$ACCOUNT"
    login_present "$ACCOUNT" || { echo "Could not save a separate ${ACCOUNT} Docker Hub login." >&2; exit 1; }
fi

if ((build)); then
    echo "Building ${IMAGE} (linux/amd64)..."
    docker build --platform linux/amd64 -t "$IMAGE" "$PROJECT_DIR"
fi

if ((push)); then
    if ! docker image inspect "$IMAGE" >/dev/null 2>&1; then
        echo "${IMAGE} has not been built on this computer. Build it first: scripts/build-fileapex.sh -docker-build" >&2
        exit 1
    fi
    echo "Pushing ${IMAGE}, built $(docker image inspect -f '{{.Created}}' "$IMAGE")..."
    docker push "$IMAGE"
fi

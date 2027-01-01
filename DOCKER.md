# FileApex Docker Deployment Guide

Welcome to the official deployment and configuration guide for running the **FileApex Daemon** inside Docker. The image is built for 64-bit Intel and AMD (`linux/amd64`).

---

## Quick Start & Network Configuration

Pairing uses multicast, which does not reach a container on Docker's default bridge network. Run the node with **host** networking (see [Docker Compose](#1-docker-compose-recommended)) or **macvlan**.

For advanced environments or dedicated setups requiring an independent IP address on your physical subnet, you can deploy using Docker's **macvlan** network driver.

### 1. Create the Macvlan Network (if you need)
Create the network by specifying your subnet, gateway, and physical host interface name:

```bash
docker network create -d macvlan \
  --subnet=xxx.xx.xx.0/24 \
  --gateway=xxx.xx.xx.1 \
  -o parent=[INTERFACE] \
  fileapex-macvlan
```

### 2. Run the Container
Run the container attaching it to your macvlan network with a dedicated static IP address:

```bash
docker run --name fileapex-daemon --rm -it -e FILEAPEX_PORT=27080 \
  --net fileapex-macvlan --ip 192.168.1.50 \
  -v fileapex-data:/app/data fileapex/fileapex-daemon:latest
```

---

## CLI Flags Reference

FileApex daemon supports helpful command-line flags to manage your configuration and setup flow:

| Flag | Purpose | Description |
| :--- | :--- | :--- |
| `--reset` | Leave the cluster | Tells the other devices the node is leaving (a signed leave record), then clears the cluster, the saved keys of the other devices and the Tailscale setup. The device id stays, so a later pairing is the same node. |
| `--setup` | Interactive Menu | A restart of an already joined node resumes on its own; use this flag to reopen the menu. Launches the full interactive configuration menu with 4 choices: <br>1. Join local cluster (listens for the pairing code of another device)<br>2. Connect to Tailscale via browser sign-in<br>3. Enter Tailscale pre-auth key<br>4. Reset the configuration and start over |
| `--join` | Join a cluster | Listens for another device's pairing broadcast and joins that device's local cluster. |
| `--tailscale` (or `--ts`) | Direct Tailscale Setup | Bypasses the main menu and goes directly to Tailscale connection methods (URL browser sign-in or pre-auth key). The node has to have joined the local cluster first, and it needs a terminal. |

Over the tailnet the node answers only through its TLS port, with the same pinned certificates as on the LAN, so every paired device must run FileApex v0.22.1 or later to reach it that way.

### Example Usage with Flags
```bash
docker run --name fileapex-daemon --rm -it -e FILEAPEX_PORT=27080 --network host \
  -v fileapex-data:/app/data fileapex/fileapex-daemon:latest --setup
```

## Environment Variables

| Variable | Purpose |
| :--- | :--- |
| `FILEAPEX_NAME` | Name shown on your other devices |
| `FILEAPEX_PORT` | File port. Set it to `27080`, as in the examples here. Without it a new node uses 27080 on its first start and 8080 after a restart |
| `FILEAPEX_TLS_PORT` | TLS port, the file port + 1 by default |
| `FILEAPEX_INBOX` | Folder for received files, `/app/data/inbox` by default |
| `FILEAPEX_ADVERTISE_IP` | Address the node announces, when the one it finds is not reachable |
| `FILEAPEX_PIN` | PIN of the device you pair with, if that device requires one |
| `FILEAPEX_ALLOW_REMOTE_DELETE` | Set to `0` to refuse deletes from paired devices. Allowed by default, and permanent because the node has no trash |
| `FILEAPEX_RUN_AS_ROOT` | Set to `1` to keep the daemon running as root |

---

## Standard Deployment Options

For everyday users, managing raw macvlan network flags can be cumbersome. We recommend standardizing deployment using **Docker Compose** or via your NAS management interface.

### 1. Docker Compose (Recommended)
Create a `docker-compose.yml` file in your project directory:

```yaml
services:
  fileapex-daemon:
    image: fileapex/fileapex-daemon:latest
    container_name: fileapex-daemon
    restart: unless-stopped
    network_mode: "host" # Needed for pairing; macvlan also works
    environment:
      - FILEAPEX_PORT=27080
    volumes:
      - fileapex-data:/app/data

volumes:
  fileapex-data:
```

Bring your stack up in the background:
```bash
docker compose up -d
```

Without Compose, this single command does the same:
```bash
docker run -d --name fileapex-daemon --restart unless-stopped --network host -e FILEAPEX_PORT=27080 -v fileapex-data:/app/data fileapex/fileapex-daemon:latest
```

The first time it starts, the node waits for a pairing broadcast. On your phone or computer choose **Add a device to this one**, then compare the number with the one in the node's log (`docker logs fileapex-daemon`) and confirm.

### 2. OpenMediaVault (OMV) & Portainer Deployment
1. Navigate to your **Portainer / Stacks** panel and click **Add Stack**.
2. Paste the `docker-compose.yml` configuration above.
3. Click **Deploy the stack**.

*(For OMV native users, ensure you have the `openmediavault-compose` plugin installed via System -> Plugins).*

### 3. Deploy on Unraid
1. Navigate to your **Docker** page and click **Add Container**.
2. Enter the following:
```
Name = fileapex-daemon
Repository = fileapex/fileapex-daemon:latest
Network type = host
Click "Add another path"
Container path = /app/data
Host path = /mnt/user/appdata/fileapex
Click "Add another variable"
Key = FILEAPEX_PORT
Value = 27080
```

3. Click **Apply** then start.  
It will automatically enter pairing mode the first time, so on your other device choose **Add a device to this one** and generate the code.


### 4. Changing the Setup of a Deployed Container
The setup menu cannot run beside the running daemon, because both need the same port. Stop the container, open the menu on the same data, then start it again.

```bash
docker stop fileapex-daemon
```

```bash
docker run --rm -it -e FILEAPEX_PORT=27080 --network host --volumes-from fileapex-daemon fileapex/fileapex-daemon:latest --setup
```

When the setup is finished, press Ctrl+C and start the container:

```bash
docker start fileapex-daemon
```

For macvlan, use your macvlan `--net` and `--ip` options in place of `--network host`.

---

## Maintenance & Updates

With Docker Compose:

```bash
docker compose pull && docker compose up -d
```

Without Compose, remove the container, pull the new image, then run your `docker run` command again. The data volume is kept:

```bash
docker rm -f fileapex-daemon
docker pull fileapex/fileapex-daemon:latest
```

---

## Encrypted connections (TLS)

With `FILEAPEX_PORT=27080` the daemon listens for files on port 27080 and for pinned mutual TLS on the file port + 1 (27081). Set `FILEAPEX_PORT` or `FILEAPEX_TLS_PORT` to use other ports. Paired devices learn the port the node announces, so nothing needs to be entered on them.
On a bridge network, which only suits a node that is already paired, set `FILEAPEX_PORT`, publish both ports with one flag and set `FILEAPEX_ADVERTISE_IP` to the host's address: `-p 27080-27081:27080-27081`. Keep the host and container port numbers the same, because the node announces the port it listens on and paired devices dial exactly that. If a port is already used on the host, set `FILEAPEX_PORT` to a free port (the TLS port follows as that port + 1) and publish that same pair, for example `FILEAPEX_PORT=28080` with `-p 28080-28081:28080-28081`. The node prints the port it could not use.

Without `FILEAPEX_PORT`, a node whose data folder already exists listens on 8080 and 8081, whichever version created the folder. If your node publishes `-p 8080:8080 -p 8081:8081`, it keeps working without the variable. To move it, set `FILEAPEX_PORT=27080` and publish the new ports.

- Between paired devices the daemon uses TLS 1.3 only, and only post-quantum hybrid key exchange (SecP384r1MLKEM1024 first, then X25519MLKEM768). A device on a build before 0.22.1 cannot connect to it, and the node cannot connect to such a device. Update every device and the node to 0.22.1 or later.
- The one exception is a paired iPhone or iPad below iOS 26, whose system has no post-quantum key exchange. It connects with X25519, still with TLS 1.3 and pinned keys.
- Uploads must carry the whole-file SHA-256. A sender that omits it gets `400 sha256_required`.
- Its key and certificate live in the data volume (`tls_key.pem`, `tls_cert.pem`), with the pairing key
  (`pair_key`) and the pins it has accepted (`tls_peers.json`). Keep the volume to keep the identity.
- The log prints a key fingerprint at start (`TLS listening ... key fingerprint abcd-1234-...`).
- After a device is paired, apps and the daemon exchange their keys on their own, using the pairing key.
  No re-pair and no prompt are needed. From then on that device talks to the daemon over TLS only, and the
  daemon refuses plain HTTP that names it, apart from pairing, presence and the key exchange.
- Devices on older builds, and any device that has not exchanged keys yet, keep using plain HTTP for presence only; everything else needs the pinned TLS connection.
- If a paired device later shows a different key, the daemon keeps the one it has and logs the change.
  Re-pair that device after checking it is really yours.
- `--reset` also clears the accepted pins and makes the daemon a new TLS key and a new signing key.

## Running as a non-root user

The daemon no longer keeps root. The container still starts as root so it can look after an existing data folder, then the daemon gives root up before it reads any state:

- A data folder that belongs to root (an older volume, or `/mnt/user/appdata/fileapex` on Unraid) is handed to the `fileapex` account (uid 10001), then used as that account.
- A data folder that already belongs to a user keeps that owner and the daemon runs as that user.
- In both cases, every file inside that root owns (from an earlier version that ran as root) is handed to the account the daemon runs as. Files another user owns are left alone. The first start after updating can take a while on a large backup folder; the log says how many entries were handed over.
- A backup folder mounted from outside the data folder is handed over only when root owns it, and only the folder itself, not what is inside it. If it is owned by someone else, make it writable for the data folder's owner.
- To keep the old behavior, set `FILEAPEX_RUN_AS_ROOT=1`.

## Membership

The node takes part in the same signed membership chain as the apps (`chain.json` and the signing key `chain_signing.key` in the data volume; keep the volume).

- It pairs on pairing protocol 2 only. If the other device is on an older version the node stops with "update it first"; the older device has to be updated, there is no fallback.
- Pairing in person makes the host's cluster win: the node's own cluster, if it had one, ends and it joins the host's.
- A node that was already in a cluster before this version upgrades in place: it keeps its place, takes its own signing key and asks an active member to bind it. No re-pair is needed.
- When another device removes the node, or the node is removed while it was offline, it lets go of the whole cluster, makes new keys and listens for a new pairing at once. There is no "removed" state to clear with `--reset` any more.
- The node never removes another device and has no pairing screen; a node always joins a host.

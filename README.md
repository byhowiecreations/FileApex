<div align="center">

# FileApex

**A local-first file manager and sharing hub for Android, macOS, Windows, and Linux.  
Browse, send and sync between your own devices without a cloud in the middle.**

[![Latest release](https://img.shields.io/github/v/release/byhowiecreations/FileApex?label=Download&color=brightgreen)](https://github.com/byhowiecreations/FileApex/releases/latest)
[![Platform](https://img.shields.io/badge/Platform-Android_|_macOS_|_Windows_|_Linux-blue.svg)](#download)
[![License](https://img.shields.io/badge/License-MIT-green.svg)](#license)
[![Status: new and moving fast](https://img.shields.io/badge/status-new_%26_moving_fast-f2a516.svg)](#download)
[![iPhone & iPad: public beta](https://img.shields.io/badge/iPhone_%26_iPad-public_beta_on_TestFlight-0D96F6?logo=apple&logoColor=white)](https://getfileapex.com/ios-beta/)

[**Download**](#download) • [**Features**](#features) • [**Pairing**](#pairing) • [**Notifications & Bulletin Board**](#notifications--bulletin-board) • [**Networking**](#networking) • [**Security**](#security) • [**Privacy**](#privacy) • [**License**](#license)

**Stores:** [Google Play](https://play.google.com/store/apps/details?id=com.fileapex) • [TestFlight beta for iPhone and iPad](https://getfileapex.com/ios-beta/)  
**Mac:** [Homebrew](https://github.com/fileapex/homebrew-tap) (`brew install --cask fileapex/tap/fileapex`)  
**Linux catalogs:** [AppImageHub](https://appimage.github.io/FileApex/) • [AM](https://github.com/ivan-hc/AM) • [deb-get](https://github.com/wimpysworld/deb-get)
</div>

## 📰 In the press

<table>
<tr>
<td width="50%" valign="top">

### [XDA Developers](https://www.xda-developers.com/thought-this-another-file-sharing-app-until-discovered-what-else-could-do/)

> *"What makes FileApex interesting is that it challenges what a file-sharing app can become."*

**Yash Patel** · Hands-on · December 13, 2026

</td>
<td width="50%" valign="top">

### [WindowsForum](https://windowsforum.com/news/fileapex-lets-windows-users-browse-android-files-and-transfer-them-without-a-cloud-account.456799/)

> *"FileApex changes who gets to reach for the file."*

Featured · December 13, 2026

</td>
</tr>
</table>

<details>
<summary><b>🌍 Read about FileApex in 5 languages</b></summary>
<br>

| | Outlet | Headline |
| :---: | --- | --- |
| 🇬🇧 | [XDA Developers](https://www.xda-developers.com/thought-this-another-file-sharing-app-until-discovered-what-else-could-do/) | I thought this was another file-sharing app, until I discovered what else it could do |
| 🇬🇧 | [WindowsForum](https://windowsforum.com/news/fileapex-lets-windows-users-browse-android-files-and-transfer-them-without-a-cloud-account.456799/) | FileApex Lets Windows Users Browse Android Files and Transfer Them Without a Cloud Account |
| 🇬🇧 | [MakeUseOf](https://www.makeuseof.com/theres-a-better-way-to-share-files-than-messaging-yourself/) | There's a better way to share files than messaging yourself |
| 🇫🇷 | [Android MT (Ouest-France)](https://android-mt.ouest-france.fr/tutoriel/comment-envoyer-photos-et-liens-du-telephone-au-pc-sans-passer-par-une-messagerie/232996/) | Comment envoyer photos et liens du téléphone au PC sans passer par une messagerie ? |
| 🇷🇺 | [bagrov.by](https://bagrov.by/fileapex-predstavlyaet-soboy-bolshe-chem-prosto-utilita-peredachi-faylov/) | Что представляет собой FileApex: больше чем просто утилита для передачи файлов |
| 🇮🇷 | [Softgozar](https://www.softgozar.com/news/57430/) | <bdi dir="rtl">FileApex؛ ابزار متن‌باز اشتراک فایل با قابلیت‌های فراتر از انتقال داده</bdi> |
| 🇨🇳 | [pic720](https://www.pic720.com/article/6b1f331c8e9f09337a73f51e) | 超越文件传输：开源工具FileApex打造跨设备管理中心 |

</details>

<p align="center">
  <img height="230" alt="Simple Home as shown on Mac" src="https://github.com/user-attachments/assets/4e71deaf-5f74-487b-ba03-7966780352cc" />
  <img height="230" alt="Kinetic menu" src="https://github.com/user-attachments/assets/946d73d8-afaa-43f5-b694-134374cff2f4" />
  <img height="230" alt="Bulletin Board" src="https://github.com/user-attachments/assets/26d7b1b5-ef22-4146-9e19-19077c08e28c" />
</p>

<p align="center">See more <a href="https://getfileapex.com/gallery/">screenshots on the website</a></p>

Pair your phone, Mac and PC once, then move files, share the clipboard, send messages and see your phone's notifications from any of them. Files go straight between your devices over your network. Anything that touches the internet is opt-in.

---

## Download

| Platform | Get it |
| --- | --- |
| **Android** | Get the `.apk` from the [latest release](https://github.com/byhowiecreations/FileApex/releases/latest) or [Google Play](https://play.google.com/store/apps/details?id=com.fileapex) |
| **macOS** (Apple Silicon / Intel, macOS 14 or newer) | Installer from the [latest release](https://github.com/byhowiecreations/FileApex/releases/latest), or [Homebrew](#macos-installation-with-homebrew): `brew install --cask fileapex/tap/fileapex` |
| **Windows** | Installer from the [latest release](https://github.com/byhowiecreations/FileApex/releases/latest) |
| **Linux** | `.deb`, `.rpm`, Arch package (`.pkg.tar.zst`), or AppImage from the [latest release](https://github.com/byhowiecreations/FileApex/releases/latest) |
| **iPhone and iPad** | Public beta on [TestFlight](https://getfileapex.com/ios-beta/) (iOS 15 or newer) |
| **Firefox Extension** | Installer from the [latest release](https://github.com/byhowiecreations/FileApex/releases/latest) |

Builds from GitHub check for updates and can install them from inside the app, after checking the file's SHA-256. The check is on by default and can be turned off in Settings. Play builds update through Google Play.

### macOS Installation with Homebrew

```bash
brew install --cask fileapex/tap/fileapex
```

The cask installs the same signed and notarized app as the release page and needs macOS 14 (Sonoma) or newer. FileApex keeps updating itself from inside the app, so `brew upgrade` leaves it alone unless you add `--greedy`.  

To remove it, run: 
```bash
brew uninstall --cask fileapex
```
Add `--zap` to also remove its settings and background service.

### Linux Installation

Download one file from the release page.

**Ubuntu, Debian (`.deb`):**

```bash
sudo apt install ./FileApex-v<version>-amd64.deb
```

Start FileApex from the application menu.

**Fedora (`.rpm`):**

```bash
sudo dnf install ./FileApex-v<version>-x86_64.rpm
```

**openSUSE (`.rpm`):**

```bash
sudo zypper install --allow-unsigned-rpm ./FileApex-v<version>-x86_64.rpm
```

**Arch (`.pkg.tar.zst`):**

```bash
sudo pacman -U ./FileApex-v<version>-x86_64.pkg.tar.zst
```

**Any distribution (AppImage):**

```bash
chmod +x FileApex-v<version>-x86_64.AppImage
./FileApex-v<version>-x86_64.AppImage
```

Nothing is installed: the file is the app, and deleting it removes the app. The first launch adds a FileApex entry to the application menu and a shortcut on the desktop, both pointing at that file, so keep it where it is or launch it again from its new location.

If the AppImage does not start and mentions FUSE, install the FUSE 2 library (`sudo apt install libfuse2t64` on Ubuntu 24.04 and later, `libfuse2` on older releases) or run it with `--appimage-extract-and-run`.

Received files go to the Downloads folder under `FileApex`.

Updating: when the app finds a new version, an AppImage replaces its own file, and a `.deb` or `.rpm` install downloads the new package to your Downloads folder and opens it in your system installer. On Arch it opens the folder, and you run the `pacman -U` command again. To update by hand, quit FileApex, then replace the AppImage or install the new package over the old one.

The AppImage also carries update information, so AppImageUpdate and AppImage catalogs can update it from the GitHub release.

**Already use a package catalog?** FileApex is also listed in [AppImageHub](https://appimage.github.io/FileApex/), [AM](https://github.com/ivan-hc/AM) (`am -i fileapex`) and [deb-get](https://github.com/wimpysworld/deb-get) (`deb-get install fileapex`).

Chromebook: the Linux app is not supported there, because the Linux container sits behind its own network and other devices cannot reach it.

---

## Features

* **Local-first explorer:** Browse and move files between paired devices on the same network. Remote image thumbnails and previews, favorites and split view are built in.
* **Multi-target sending:** Push files and folders to several online devices at once.
* **Resumable transfers:** A dropped connection resumes from the byte where it stopped, and every file is checked with a SHA-256 before it counts as done.
* **Receive folder:** Incoming files land in `Download/FileApex` on Android and `~/Downloads/FileApex` on desktop.
* **System sharing:** macOS Finder and Share extension, Windows Share and Send To, Android Direct Share targets for paired devices, and desktop drag-and-drop (plus a menu-bar / system-tray Drop Box). The menu-bar and tray menu lists your devices by type, sends your clipboard to one, opens its files, checks batteries when you tap, and posts to the Bulletin Board.
* **Clipboard sharing (opt-in):** Send your clipboard or a link to any paired device, in any direction. Links open in the default browser, and copied images sync too.
* **Friends and Groups:** Invite contacts for file-only sending over Iroh without pairing them into your personal device cluster. Not available on Intel Macs.
* **Share as a link (opt-in):** Turn one file into a link that works once, so someone without FileApex can download it in a browser. It goes from your device through a relay that stores nothing, end-to-end encrypted, and asks for your OK first. Not available on Intel Macs.
* **Device details:** Battery, charging state, processor, storage, RAM and network for every paired device, and which key exchange each one supports.
* **Backup & Sync (Android):** Automatically copy chosen folders, such as Camera and Screenshots, from your phone to one of your devices. Unchanged files are never sent again.
* **Android widgets:** Home-screen widgets for quick actions, a device card with a battery check, a drop target for sending files and your Bulletin Board.
* **Locate phone:** Make a paired phone ring from your computer.
* **Themes and layouts:** Pick the layout that suits you, including Simple, built for one phone and one computer.
* **Background persistence (Android):** Keeps the share server reachable, with battery guidance, a watchdog and optional restart after reboot.
* **Command line:** A CLI and terminal dashboard on desktop for scripting. On Mac and Linux, FileApex can also run as a background service with no window.
* **Firefox extension:** Send the active browser tab to your Bulletin Board or to one device, from a popup that lists your devices.

---

## Pairing

No typing IP addresses. Generate a QR code on one device, then on the other use **Join** to scan it, enter the 6-digit code, or automatically detect code broadcast. An optional PIN lock gates pairing and browsing, and can block a device for five minutes after five wrong PINs.

---

## Notifications & Bulletin Board

**Bulletin Board** sends a text message or file to all your paired devices at once. Delete a message on one device or on all of them, and the notification is removed from the shade too. With a Google account linked it can also reach Android devices on cellular.

**Phone notifications on your computer (opt-in):** Choose which apps on your phone share their notifications. Messages, email and everything else appear in separate lists on the computer, where you can reply to messages or dismiss them on the phone. Nothing is stored, and verification codes stay on the phone by default.

**Low battery alert:** An Android device that hits low battery posts a notice to the board, and removes it once it is charging again.

---

## Networking

|  |  |
| --- | --- |
| **Same network** | Discovery and transfer over Wi-Fi or Ethernet, after paired. |
| **Tailscale** | Reach paired devices across networks through your tailnet, using [Tailscale](https://tailscale.com)'s embedded `tsnet`. Tailscale 1.106 and later adds a hybrid ML-KEM-768 handshake to its own tunnel, and FileApex's mutual TLS runs inside it. |
| **Iroh** | Reach paired devices over the internet by device key, with no IP address needed (public or self-hosted relay), using [Iroh](https://www.iroh.computer) from [n0 computer](https://n0.computer). Not available on Intel Macs. |
| **Docker** | Run the FileApex daemon as an always-on node. See [DOCKER.md](DOCKER.md). |
| **Google account (opt-in)** | Cloud presence and wake signals, plus an optional Google Drive relay for sending files to a device on another network. Files stay on your devices otherwise. |

---

## Security

* **Post-quantum key exchange.** Connections between your devices use mutual TLS 1.3 with pinned device keys and a hybrid post-quantum key exchange: ML-KEM combined with a classical curve, so traffic recorded today cannot be opened by a future quantum computer. Desktop and Docker nodes offer SecP384r1MLKEM1024 first, then X25519MLKEM768, and refuse a peer that offers only classical groups, except a paired iPhone or iPad below iOS 26, whose system has no post-quantum exchange. Android offers X25519MLKEM768, and Iroh connections between your devices prefer it too. Two things use a classical exchange: the end-to-end layer of a one-time link, although FileApex's own relay also offers the hybrid exchange on the outer connection from each side.
* **Messages through Google.** With a Google Account linked, small encrypted messages can go through Google push. From 0.24.3, two paired devices agree on a shared secret over their direct post-quantum connection and mix it into the lock on these messages, so breaking the classical curve alone does not open them. Until both devices are on 0.24.3 and have connected directly once, the classical lock is used for clipboard text, and Bulletin Board text is not sent this way.
* **AES-256 where a desktop is an end.** A desktop end pins TLS_AES_256_GCM_SHA384. Android-to-Android and Docker connections may use AES-128-GCM, because those stacks do not let FileApex restrict the suite. The key exchange is what a future quantum computer threatens, and it is hybrid on every direct connection between these devices.
* **Peers must be on 0.22.1 or later.** A peer on an older build is shown as "update required" and is refused file and API routes, because older builds cannot be held to the post-quantum exchange and the file checks.
* **Every file is checked.** Uploads, resumes and downloads carry a SHA-256 that must match before a file is finished. Incoming data stays in a scratch file until then, and a move or copy never deletes the source before the destination is verified.
* **Removed devices lose access at once.** Removing a device closes its open connections on the LAN, tailnet, Iroh and Docker nodes, replaces the cloud record key, and asks you to review the Iroh relay token. Removal is a signed record in the cluster's membership chain, not a local flag.
* **Keys rotate.** Chain signing keys (Ed25519, with a committed next key), the mTLS key and the end-to-end key rotate every 90 days. The device keeps its id, and peers accept a new key only from a record the old key signed.
* **Also:** Bulletin Board items are signed by the device that wrote them and checked by every receiver, private keys in the apps are sealed and never kept in plain text (Android Keystore, macOS Keychain, Windows DPAPI, and on Linux a key file only your user can read), and file paths are removed from logs. The Docker node keeps its keys in its data volume, so protect that volume.

To report a vulnerability privately, see [SECURITY.md](SECURITY.md).

---

## Acknowledgements

FileApex builds on the work of others:

- **[Tailscale](https://tailscale.com)**: the open-source ([BSD-3-Clause](https://github.com/tailscale/tailscale/blob/main/LICENSE), [source](https://github.com/tailscale/tailscale)) `tsnet` library gives FileApex private, encrypted connections between your devices across networks. Thank you to the Tailscale team for making it open and embeddable.
- **[Iroh](https://www.iroh.computer)** by [n0 computer](https://n0.computer): open source ([MIT and Apache-2.0](https://github.com/n0-computer/iroh), [Kotlin bindings](https://github.com/n0-computer/iroh-ffi)), peer-to-peer connections by key, with hole punching and relays, so paired devices can find each other over the internet. Thank you to the Iroh team and contributors.
- **[Conscrypt](https://github.com/google/conscrypt)** by Google ([Apache-2.0](https://github.com/google/conscrypt/blob/master/LICENSE)), with BoringSSL inside: the TLS provider in the Android app, which gives it the post-quantum key exchange.
- **[Eclipse Temurin](https://adoptium.net) and [Amazon Corretto](https://aws.amazon.com/corretto/)**: the OpenJDK builds bundled as the Java runtime in the desktop apps (Corretto on Intel Macs), under GPL-2.0 with the Classpath Exception.

Their licence notices, and those of the Go libraries behind the Tailscale bridge, are reproduced in [THIRD_PARTY_LICENSES.md](THIRD_PARTY_LICENSES.md), which also ships inside the app. Tailscale, Iroh and Amazon Corretto are trademarks of their respective owners. FileApex is not affiliated with or endorsed by them.

---

## Privacy

FileApex has no ads, trackers or analytics. Read the full policy, with every permission and optional service explained, in [PRIVACY.md](PRIVACY.md).

---

## License

This project is licensed under the MIT License

<details>
<summary>Full license text</summary>

MIT License

Copyright (c) 2026 ByHowieCreations

Permission is hereby granted, free of charge, to any person obtaining a copy
of this software and associated documentation files (the "Software"), to deal
in the Software without restriction, including without limitation the rights
to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all
copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
SOFTWARE.

</details>

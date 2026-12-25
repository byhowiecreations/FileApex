# FileApex Privacy Policy

**Effective Date:** Dec 22, 2026
**Developer:** ByHowieCreations
**Application:** FileApex (Android, iPhone, macOS, Windows, Linux)
**Contact:** byhowiecreations@gmail.com

## Summary

FileApex is a local-first, peer-to-peer file manager. By default, all file transfers, clipboard sharing, and messaging happen directly between your paired devices over your local network, and nothing you send touches external servers. Optional, opt-in features (Google Account, Firebase Cloud Messaging, Google Drive, Tailscale, Iroh, one-time links) add cross-network convenience and use the services listed below when enabled. Two small checks on GitHub, for updates and for critical notices, are on by default and can be turned off.

FileApex has no ads, no third-party trackers, no analytics SDKs, and does not sell or monetize user data.

## What We Collect and Why

**Files (Local mode, default):** Transferred directly between paired devices over LAN via mutual TLS (mTLS) with pinned device certificates. Saved to `Download/FileApex/` (Android) or `~/Downloads/FileApex/` (macOS, Windows, Linux). Never uploaded to external servers in this mode.

**Files (Cloud Relay, opt-in):** If you enable Google Drive Relay, files/attachments are stored in a `FileApex Relay` folder in your own Google Drive, and receiving devices download them directly from that folder. By default they are stored as they are, so you can also open them in Drive yourself; turn on "Encrypt files" to encrypt them before upload, in which case only the file names stay visible. Google limits the app to files FileApex itself created, so it cannot see or modify other files in your Drive.

**Device pairing metadata:** Device name, hardware model/OS, local IP and port, battery/storage/RAM (shown in Device Details; iPhone and iPad never report storage or running time), and cryptographic pairing tokens, and public keys. If you set a PIN, it is stored only on the device you set it on, encrypted. This is kept in a local database on your device, where device names, addresses and message text are encrypted. When you remove a device it loses access at once. A signed record of the removal, with the device's id, public keys and last known name, stays on your devices so that it cannot come back without being paired again; it is erased when you leave the cluster or clear the app's data.

**Device list for linked devices.** If you link a Google Account, FileApex keeps a small list of your devices in Firebase, a Google service set up for FileApex, so they can find each other. It is not a copy of your data: your files, messages, clipboard and notifications are never in it. Other FileApex users cannot see it.

- **Encrypted, readable only by your devices:** device names and network addresses. The keys exist only on your devices, so neither Google nor the developer can read them. Every version since 0.19.8 (October 2026) does this. Earlier development versions stored them unencrypted, and those versions can no longer connect to current ones. If your account still lists a device on such an old version, update it or remove it so that nothing is stored the old way.
- **Not encrypted:** a device id, hardware model, platform, app version, public keys, push token, and the time the device was last active. Google also holds the email address and name of the account you signed in with. The linked email address and account id are included in your phone's Google backup, so a reinstalled app can offer to link again (Google calls this requirement Zero-Tap Sign-In restoration, which developers must implement using the Restore Credentials API (part of Android's Credential Manager)).

Access rules limit the list to your own signed-in account. As with any service, the developer runs the Firebase project and so could technically see the part that is not encrypted. It is used only to connect your devices.

**Bulletin Board (messages/notes):** Stored locally by default. If Google Account is linked, message text, attachment names/sizes, and Drive file references are encrypted for each receiving device and sent via Firebase Cloud Messaging so your other devices get pushed notifications. Deleting a message removes it locally, or you can send a retraction broadcast to remove it from all paired devices and, if it had an attachment, from Google Drive.

**Broadcast Notifications (opt-in, Android):** If you turn this on, FileApex reads notifications from the apps you choose and sends them end-to-end encrypted to one paired device you select. Nothing is shared until you enable it, grant notification access in Android settings, and switch on individual apps. Notifications containing verification codes are not sent unless you allow them. Ongoing and silent notifications are never sent. Notification content is held in memory on the receiving device only, is never written to disk or logs, and is gone when the app closes.

**Clipboard sharing (opt-in):** Local sharing is point-to-point and end-to-end encrypted. If you enable Cellular Clipboard Sharing, the encrypted ciphertext (not plaintext) is relayed through Firebase Cloud Messaging so it reaches a paired Android device off Wi-Fi. It can be sent from an Android device or a computer, and the setting is off by default. Google cannot read the content. Clipboard content is not continuously monitored or logged unless you actively enable the designated background clipboard mode; clipboard history is never stored externally.

**Clipboard Accessibility Service (Android, non-Play builds only, opt-in):** Android does not let apps read the clipboard while they are in the background. The optional Accessibility Service works around this by noticing copy actions (taps on Copy or Cut, text selection and focus changes) in other apps so FileApex can read what you copied. To do that it can see the text you select or edit in the app you are copying from, and that app's name. This text is kept in memory only, is used only to work out what you copied, and is shared with your paired devices (end-to-end encrypted) only when Clipboard Sharing is on and a copy is detected. It is not stored, uploaded, logged, or used for anything else, and the service does not perform actions on your behalf. It runs only after you turn it on in Android Accessibility settings and in FileApex, and you can turn it off at any time. **This feature is not included in Google Play builds.**

**Shizuku (Android, non-Play builds only, opt-in):** If you already use the separate Shizuku app and authorize FileApex inside it, FileApex can read the clipboard while it is in the background through Shizuku. It is off by default, used only to read the clipboard for Clipboard Sharing, and handled exactly like other clipboard content. FileApex does not install or start Shizuku. **This feature is not included in Google Play builds.**

**Critical Notifications (all builds):** After telling you about it once, FileApex can read a small public file from the FileApex GitHub page that lists notices about major bugs or updates that break features. The file is signed, and FileApex shows only the notices that apply to your version, platform and the features you use. The request carries no device, account, version or other identifier; GitHub sees your IP address, as with any download. The setting is on by default, is explained the first time you use it, and can be turned off at any time in Settings, after which FileApex never makes this request. Notices appear only inside your Bulletin Board on your own device and are never sent to other devices.

**App updates (Android and desktop, non-Play builds):** When update checks are on, FileApex asks the GitHub Releases API for the latest public version, downloads the update file from GitHub when you choose to update, and hands it to the installer. FileApex checks the file's SHA-256 against the one GitHub publishes. Update checks are on by default and can be turned off in Settings. On Android the system asks you to confirm, and Android only installs an update that carries the same package name and signing key as the installed app. No device or personal identifiers are sent. An update shared by one of your paired devices through the Bulletin Board is offered the same way. Google Play builds update only through Google Play and do not include this.

**Notifications you choose to share.** If you turn on Broadcast Notifications, FileApex on your phone reads the notifications of the apps you selected and sends the sender or chat name, the title, the recent message text and whether the notification can be replied to, to the one paired device you chose. Everything travels end to end encrypted between your two devices and never through a FileApex server. The receiving device keeps this only in memory while the app runs; it is not written to disk, not logged and not backed up, and it is gone when the app exits. Nothing is read from apps you did not select, and verification codes are skipped unless you turn them on.

**Clearing and replying.** When you open a notification on the receiving device, FileApex tells your phone which notification you saw so it can dismiss it. If you reply, the text you type is sent encrypted to your phone, which passes it to the app that sent the notification, exactly as if you had typed it in the notification's reply box. The reply text is not stored by FileApex.

**Feedback.** FileApex never sends reports on its own. If you choose Report an Issue / Feedback, it opens an email with diagnostic logs attached or a Google Form filled in with your app version and device information. Nothing is sent until you send it yourself.

**Windows popups.** If you turn on "Notifications from connected phone" on Windows, the sender and message text are shown in a Windows notification on that computer. Windows may keep notification text in its own notification history, which FileApex does not control.

**Permission and app list.** Reading notifications uses Android's Notification Access setting, which you grant yourself and can revoke at any time. To show the list of apps you can pick from, FileApex asks Android which installed apps have a launcher icon, using a narrow package-visibility declaration. It does not request the broader permission to see every installed app. The list stays on your phone and is used only to show you the choices; only the apps you turn on are ever read.

**Camera:** Optional, used only to scan a pairing QR code as a backup to the default 6-digit pairing method. Frames are processed in memory; nothing is saved or uploaded.

**iPhone app:** The iPhone app works on your local network only. It has no Google sign-in, Google Drive relay or Google push messages, and it never checks for updates itself; the App Store does that. Received files are saved in the FileApex folder, which you can see in the Files app. If you allow access to Photos, FileApex shows your library so you can pick what to send, and your own paired devices can browse it while FileApex is open. You can choose to save received pictures and videos into Photos, and you can take the permission back at any time in iOS Settings. The clipboard is read only when you send or paste. The camera is used only to scan a pairing QR code.

**Apple Push Notifications (iPhone and iPad):** iOS closes apps in the background, and only Apple's push service (APNs) can reach them then. From version 0.24.4, the app can show a notification when one of your paired devices has a file waiting for a closed iPhone or iPad. iOS asks for your permission first, and you can turn it off at any time in iOS Settings, Notifications, FileApex. It needs no Google Account. Your iPhone or iPad gets a push token from Apple and gives it only to your own paired devices, over their encrypted connection. When a file waits, the sending device passes that token and its own device name to the FileApex message relay on Cloudflare, which hands them to Apple. The relay stores neither. The notification carries the name of the sending device, and no file names, file contents, messages or clipboard content. Apple delivers the notification and handles it under its own privacy policy. When you turn notifications off, your devices delete the token the next time they connect to the iPhone or iPad.

## Third-Party Services

Everything here is off until you turn it on, except the two GitHub checks, which are on by default and can be turned off in Settings.

| Service | Purpose | Data Involved |
|---|---|---|
| Firebase Cloud Messaging (Google) | Push signaling, wake notifications | Device push tokens, connection signaling, encrypted Bulletin Board text and attachment details, encrypted clipboard text |
| Firebase Authentication and Firestore (Google) | Sign-in, and the list of your devices described above. If you allow Device Details over cellular, they pass through here encrypted | Account email and name, the device list, encrypted Device Details |
| Apple Push Notification service (Apple) | Notifies a closed iPhone or iPad app that a paired device has a file waiting | Device push token, name of the sending device |
| Google Drive API (Google) | Optional file relay & attachment storage | Files stored in your own `FileApex Relay` Drive folder |
| Google Sign-In / OAuth (Google) | Account authentication | OAuth tokens, kept on the device that signed in |
| GitHub Releases API | Update checks | Public release tag lookup only, no identifiers sent |
| GitHub (raw file) | Critical Notifications | One public file, `notice/notice.json`, fetched without any identifier; GitHub sees your IP address as for any download |
| FileApex message relay (Cloudflare) | Adds the API key and passes push messages to Google. Used only when a Google Account is linked | Device push tokens and the message, which are not stored. It also checks and updates the list of your devices in Firebase |
| Tailscale | Optional. Connects your devices across networks through your own tailnet | Handled under your Tailscale account and Tailscale's privacy policy: device name and network addresses. File contents are encrypted between your devices |
| Iroh relay (n0 computer's public relays, or one you host) | Optional. Connects your devices, and Friends, across networks | IP addresses, connection ids, timing and amount of data. Contents are encrypted end to end |
| FileApex link relay and website (relay.getfileapex.com, getfileapex.com) | Optional. One-time links, described below | Described under Share as a link |

If you never sign in with Google, enable cloud relay or allow notifications on a paired iPhone or iPad, none of these are contacted, and FileApex runs entirely offline on your local network, with the exception of the GitHub update check and the Critical Notifications check described above. Both are on by default and you can turn each off in Settings.

**Cloud messages.** If you link a Google Account, FileApex sends its push messages through a small relay on Cloudflare. The relay exists only to add the developer's Google API key, so the key is not stored in the app. It passes each message to Google and does not keep it. It also checks that a device belongs to your account and records that in Firebase. If you never link a Google Account, it is never contacted, except for Apple push notifications if you allow notifications on a paired iPhone or iPad.

**Share as a link.** You can turn one of your files into a link that works once, so a person without FileApex can download it in a browser. The file is never uploaded: it goes from your device to their browser while FileApex stays open, through an Iroh relay that cannot read it because the transfer is encrypted to a key made only for that link. The web page at getfileapex.com/drop/ is a static page; everything it needs (a one-time secret, the file name, the size) sits after the `#` in the link, which browsers never send to the website. The website and the relay can see that a page was opened and, roughly, when and how much data moved. They cannot see the file name or the contents. When a link is made the app also tells the FileApex website (hosted on Cloudflare) which temporary endpoint ids may use the FileApex relay for that link (the device's temporary id and two ids derived from the link's secret) and when they expire; the ids are deleted when they expire. This needs no account or sign-in. The website does not receive the secret, the file name, the size or the contents; like any web request it sees the IP address of whoever contacts it. If the website cannot be reached, the link uses n0's public relay instead. The page connects only to getfileapex.com and to the one relay named in the link; it does not use any address lookup service or test other relays. The software on the page and its licences are listed at getfileapex.com/drop/licenses.txt. The link carries no IP address of yours and no file path. Anyone who holds the link can download the file until it has been downloaded once, you stop sharing, or its time limit (15 minutes to 24 hours, which you choose) runs out. The page has no analytics, cookies or account. FileApex asks you to accept the use of a relay server before the first link is made, and you can withdraw that at any time under Settings, Security & Access Control, Share as link; withdrawing it hides the action and stops any open link.

## Permissions

| Permission | Purpose |
|---|---|
| Storage / All Files Access | Browse, send, and receive files |
| Local Network / Wi-Fi | Discover and connect to paired devices |
| Notifications | Transfer progress, incoming files, Bulletin Board alerts |
| Photos (iPhone and iPad, optional) | Browse and send your pictures and videos, and save received ones |
| Camera (Android and iPhone, optional) | Backup QR pairing method |
| Foreground Service & Boot (Android, optional) | Keeps local server reachable in the background |
| Battery & Power Status | Device Details screen, low-battery alerts |
| Nearby Wi-Fi (Android, optional) | Network name in Device Details |
| Phone State (Android, non-Play builds, optional) | Carrier and network type in Device Details |
| Exact alarms (Android, non-Play builds, optional) | Restart the share server if the system stopped it |
| Notification access (Android, optional) | Read notifications from apps you select so they can be shown on a paired device |
| Install unknown apps (Android, non-Play builds) | Hands a downloaded FileApex update to the Android installer; you confirm each install |
| Accessibility Service (Android, non-Play builds, optional) | Detects copy actions so Clipboard Sharing works in the background |
| Shizuku access (Android, non-Play builds, optional) | Reads the clipboard in the background if you authorize FileApex in Shizuku |

**No location tracking:** FileApex does not request or collect GPS or precise location data.

## Security

- Pairing requires a QR scan or a code that you compare and confirm on both devices.
- Paired devices authenticate and encrypt direct connections using mutual TLS 1.3 with pinned EC certificates on LAN, the same inside WireGuard on Tailscale (`tsnet`), and TLS 1.3 over QUIC on Iroh. These connections use a hybrid post-quantum key exchange (ML-KEM combined with a classical curve). An iPhone or iPad has it from iOS or iPadOS 26. Below that, its direct connections use the classical curve alone.
- Optional PIN lock can be set to gate pairing and file browsing.
- Clipboard content and mirrored phone notifications are end-to-end encrypted on-device (AES-256-GCM). Friends transfers and one-time browser links (`getfileapex.com/drop`) are end-to-end encrypted with TLS 1.3 over QUIC.
- Keys and sensitive text stored by the app are encrypted on the device, with the key held by Android Keystore, macOS Keychain or Windows DPAPI, and on Linux by the desktop keyring or a key file only your user can read. The Docker node keeps its keys in its data volume.

## Data Deletion

Removing a device ends its access immediately; what is kept is described under Device pairing metadata. On Android, clearing app data or uninstalling FileApex wipes all local databases, settings, and credentials. On a computer, uninstalling leaves the app's data folder in place, so delete it yourself: `~/Library/Application Support/com.fileapex` on macOS, `%LOCALAPPDATA%\FileApex` on Windows, `~/.local/share/FileApex` on Linux. Received files are yours and are never deleted by uninstalling. Files in your `FileApex Relay` Drive folder are deleted 72 hours after upload unless you turn that off or pin them, and you can delete them at any time in Settings.

## Children's Privacy

FileApex does not knowingly collect personal information from children under 13 (or 16 where applicable). The app operates locally and peer-to-peer without requiring an account.

## Changes to This Policy

This policy may be updated to reflect new features or regulatory requirements. Updates will be posted here.

## Contact

byhowiecreations@gmail.com

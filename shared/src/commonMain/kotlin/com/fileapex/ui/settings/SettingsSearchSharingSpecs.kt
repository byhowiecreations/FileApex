package com.fileapex.ui.settings

import com.fileapex.ui.SettingsMenuIds

/** On two pages, as the switch is. */
internal val removePhotoDataEntry =
    SubFeatureIndex("remove_photo_data", "Remove photo details", listOf("location", "gps", "exif", "metadata", "camera", "photo", "remove", "details"))

/** Search entries for the pages about what this device shares and how others reach it. */
internal val sharingSearchSpecs: Map<String, SearchEntrySpec> = mapOf(
        SettingsMenuIds.SHARE_PORT to SearchEntrySpec(
            titleKey = "share_port",
            fallbackTitle = "Share port",
            docKeywords = listOf("port", "share", "8080", "docker", "conflict", "in use", "network", "firewall"),
            subFeatures = listOf(
                SubFeatureIndex("share_port", "Port other devices connect to", listOf("docker", "busy", "taken", "change", "extension"))
            )
        ),
        SettingsMenuIds.SHARE_TARGETS to SearchEntrySpec(
            titleKey = "share_targets",
            fallbackTitle = "Share sheet and shortcuts",
            docKeywords = listOf("share", "sheet", "shortcut", "launcher", "long press", "order", "devices", "direct share", "icon"),
            subFeatures = listOf(
                SubFeatureIndex("share_targets", "Devices and Bulletin Board listed in the share sheet and app icon shortcuts", listOf("order", "hide", "pin", "bulletin board"))
            )
        ),
        SettingsMenuIds.SHARED_DRIVES to SearchEntrySpec(
            titleKey = "shared_drives",
            fallbackTitle = "Drives and receive folder",
            docKeywords = listOf("drive", "drives", "disk", "volume", "external", "usb", "d:", "partition", "share", "browse", "receive", "save", "download", "downloads", "folder", "location", "dcim", "photos", "videos", "gallery", "type", "types", "file", "documents", "music", "sort"),
            subFeatures = listOf(
                SubFeatureIndex("shared_drives_switch", "Share other drives with paired devices", listOf("external", "usb", "disk", "partition", "volume")),
                SubFeatureIndex("receive_folder", "Receive folder", listOf("save", "download", "downloads", "location", "folder", "default")),
                SubFeatureIndex("receive_types", "Folders by file type", listOf("photos", "images", "videos", "audio", "music", "documents", "apk", "sort", "type")),
                SubFeatureIndex("save_media_to_dcim", "Save photos and videos to DCIM", listOf("dcim", "photos", "images", "videos", "gallery"))
            )
        ),
        SettingsMenuIds.SHARE_LINK to SearchEntrySpec(
            titleKey = "share_link_page_title",
            fallbackTitle = "Share as a Link",
            docKeywords = listOf("share", "link", "browser", "relay", "public", "hide", "ip", "drop", "url", "photo", "exif", "camera", "remove", "details", "location"),
            subFeatures = listOf(
                SubFeatureIndex("share_link_page_title", "Browser relay link settings", listOf("link", "browser", "relay", "hide", "ip")),
                removePhotoDataEntry
            )
        )
)

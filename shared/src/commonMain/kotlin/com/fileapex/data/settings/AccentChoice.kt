package com.fileapex.data.settings

/** The accents a user can pick for the light themes, as stored; the colors each one draws are mapped in the theme. */
enum class AccentChoice(val storage: String) {
    Blue("blue"),
    Teal("teal"),
    Indigo("indigo"),
    Violet("violet"),
    Rose("rose"),
    Orange("orange"),
    Green("green"),
    Slate("slate");

    companion object {
        fun fromStorage(value: String): AccentChoice? = entries.firstOrNull { it.storage == value }

        /** Clean is a neutral light theme and starts blue; the others keep the brand teal. */
        fun defaultFor(theme: AppTheme): AccentChoice = if (theme == AppTheme.CLEAN) Blue else Teal
    }
}

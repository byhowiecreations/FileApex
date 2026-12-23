package com.fileapex.util

import kotlin.io.encoding.Base64

/** Standard alphabet. Encodes with padding; decodes with or without it, as `java.util.Base64.getDecoder()` did. */
val Base64Std: Base64 = Base64.withPadding(Base64.PaddingOption.PRESENT_OPTIONAL)

/** URL-safe alphabet. Encodes without padding; decodes with or without it, as `java.util.Base64.getUrlDecoder()` did. */
val Base64Url: Base64 = Base64.UrlSafe.withPadding(Base64.PaddingOption.ABSENT_OPTIONAL)

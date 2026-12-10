package com.fileapex.security.tls

import javax.net.ssl.SSLParameters

internal actual fun setNamedGroups(parameters: SSLParameters, groups: Array<String>) = Unit

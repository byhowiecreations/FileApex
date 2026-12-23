package com.fileapex.tailscale

import java.io.OutputStream

fun writeTailscaleDialToken(output: OutputStream, token: String) {
    output.write(tailscaleDialTokenBytes(token))
}

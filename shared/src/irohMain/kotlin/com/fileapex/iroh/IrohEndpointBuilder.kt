package com.fileapex.iroh

import computer.iroh.EndpointBuilder

/** The one place an Iroh endpoint starts from: the platform has to be prepared before the first one is built. */
internal fun newIrohEndpointBuilder(): EndpointBuilder {
    prepareIrohPlatform()
    return EndpointBuilder()
}

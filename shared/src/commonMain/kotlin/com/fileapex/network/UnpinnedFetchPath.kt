package com.fileapex.network

/** The one path that may be read from a peer whose TLS key is not pinned: a list of signed records, checked record by record. */
internal const val UNPINNED_CHAIN_PATH = "/api/v1/membership/chain"

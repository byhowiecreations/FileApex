package com.fileapex.platform

/** App-private folder for encrypted copies waiting to upload. The system may clear cache folders, so it is not one. */
expect fun driveRelayOutboxDirectory(): String

package com.alicious.streambox.platform

/** Marketing version shown in Settings (e.g. "1.0.0"). */
expect fun platformAppVersion(): String

/** Device model sent to media servers as the device name (e.g. "iPhone", "Pixel 8"). */
expect fun platformDeviceModel(): String

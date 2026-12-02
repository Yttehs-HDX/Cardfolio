package com.shettydev.cardfolio.backup
import kotlinx.cinterop.*
import platform.Foundation.*
import platform.UIKit.*

import okio.FileSystem

internal actual val platformFileSystem: FileSystem = FileSystem.SYSTEM

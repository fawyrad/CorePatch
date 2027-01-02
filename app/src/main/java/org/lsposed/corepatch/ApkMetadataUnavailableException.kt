package org.lsposed.corepatch

import java.io.File
import java.io.IOException

/** An APK whose native assets cannot be loaded has no usable package identity. */
internal class ApkMetadataUnavailableException(file: File, cause: IOException) :
    IOException("APK package metadata is unavailable: $file ($cause)", cause)

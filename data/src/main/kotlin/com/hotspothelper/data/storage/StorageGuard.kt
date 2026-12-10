package com.hotspothelper.data.storage

import com.hotspothelper.core.model.settings.AppSettings
import java.io.File

// Free-space check for the volume that holds capture files.
// Capture stops below the guard so the phone is never filled by a running session.
// @param dir File - directory on the capture volume
// @param guardBytes Long - minimum free bytes to keep capturing
class StorageGuard(
    private val dir: File,
    private val guardBytes: Long = AppSettings.LOW_STORAGE_GUARD_MB * BYTES_PER_MB,
) {
    fun freeBytes(): Long = dir.usableSpace

    // usableSpace returns 0 when the path cannot be read, which also counts as low.
    fun isLow(): Boolean = freeBytes() < guardBytes

    companion object {
        const val BYTES_PER_MB = 1024L * 1024L
    }
}

package com.hotspothelper.core.shell

import java.io.File
import java.security.MessageDigest

// Outcome of checking the bundled tcpdump binary.
sealed interface BinaryStatus {
    data class Ok(val path: String, val sha256: String) : BinaryStatus

    // The build was made without tools/build-tcpdump.sh having produced the binary.
    data object NotBundled : BinaryStatus

    data class Missing(val path: String) : BinaryStatus

    data class ChecksumMismatch(val expected: String, val actual: String) : BinaryStatus
}

// Pure SHA-256 check of a binary against an expected hash.
object BinaryVerifier {
    // @param file File - binary to hash
    // @param expected String - hex SHA-256, or empty when the build bundled no binary
    fun verify(file: File, expected: String): BinaryStatus {
        if (expected.isBlank()) return BinaryStatus.NotBundled
        if (!file.isFile) return BinaryStatus.Missing(file.path)
        val actual = sha256(file)
        return if (actual.equals(expected.trim(), ignoreCase = true)) {
            BinaryStatus.Ok(file.path, actual)
        } else {
            BinaryStatus.ChecksumMismatch(expected.trim().lowercase(), actual)
        }
    }

    fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                digest.update(buffer, 0, n)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}

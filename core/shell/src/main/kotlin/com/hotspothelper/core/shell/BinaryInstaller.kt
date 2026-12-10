package com.hotspothelper.core.shell

import javax.inject.Inject
import javax.inject.Named
import javax.inject.Singleton

// Verifies libtcpdump.so in nativeLibraryDir against the hash baked in at build time.
// Runs before every capture so a swapped or corrupted binary is never executed as root.
// @param expectedSha256 String - BuildConfig.TCPDUMP_SHA256, empty when the build had no binary
@Singleton
class BinaryInstaller @Inject constructor(
    private val paths: RuntimePaths,
    @Named(EXPECTED_SHA256) private val expectedSha256: String,
) {
    fun verify(): BinaryStatus = BinaryVerifier.verify(paths.tcpdumpBinary, expectedSha256)

    companion object {
        const val EXPECTED_SHA256 = "tcpdump_sha256"
    }
}

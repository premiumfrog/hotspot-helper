package com.hotspothelper.app.di

import com.hotspothelper.BuildConfig
import com.hotspothelper.core.shell.BinaryInstaller
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Named

// Build-time values that lower modules need but cannot read from BuildConfig themselves.
@Module
@InstallIn(SingletonComponent::class)
object AppModule {
    @Provides
    @Named(BinaryInstaller.EXPECTED_SHA256)
    fun tcpdumpSha256(): String = BuildConfig.TCPDUMP_SHA256
}

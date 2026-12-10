package com.hotspothelper.blocking.di

import com.hotspothelper.blocking.BlockModeController
import com.hotspothelper.core.model.port.DiagnosticsProbe
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

// Exposes the offload read-out to the Diagnostics page through the model port.
@Module
@InstallIn(SingletonComponent::class)
abstract class BlockingModule {
    @Binds
    abstract fun diagnosticsProbe(impl: BlockModeController): DiagnosticsProbe
}

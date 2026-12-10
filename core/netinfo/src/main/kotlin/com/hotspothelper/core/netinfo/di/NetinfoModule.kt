package com.hotspothelper.core.netinfo.di

import com.hotspothelper.core.model.port.HotspotStateSource
import com.hotspothelper.core.netinfo.DefaultInterfaceAddressSource
import com.hotspothelper.core.netinfo.HotspotMonitor
import com.hotspothelper.core.netinfo.InterfaceAddressSource
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

// Binds hotspot detection to the model-level port the UI and service consume.
@Module
@InstallIn(SingletonComponent::class)
abstract class NetinfoModule {
    @Binds
    abstract fun hotspotStateSource(impl: HotspotMonitor): HotspotStateSource

    @Binds
    abstract fun interfaceAddressSource(impl: DefaultInterfaceAddressSource): InterfaceAddressSource
}

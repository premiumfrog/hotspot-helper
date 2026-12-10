package com.hotspothelper.service.di

import com.hotspothelper.core.model.port.EnvironmentChecker
import com.hotspothelper.core.model.port.LiveEventSource
import com.hotspothelper.core.model.port.SessionController
import com.hotspothelper.service.DefaultEnvironmentChecker
import com.hotspothelper.service.ServiceSessionController
import com.hotspothelper.service.SessionCoordinator
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

// Exposes the service through the ports in :core:model, which is all features can see.
@Module
@InstallIn(SingletonComponent::class)
abstract class ServiceModule {
    @Binds
    abstract fun sessionController(impl: ServiceSessionController): SessionController

    @Binds
    abstract fun liveEvents(impl: SessionCoordinator): LiveEventSource

    @Binds
    abstract fun environmentChecker(impl: DefaultEnvironmentChecker): EnvironmentChecker
}

package com.hotspothelper.core.shell.di

import com.hotspothelper.core.shell.CommandRunner
import com.hotspothelper.core.shell.LibsuCommandRunner
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

// Binds the libsu-backed runner as the app's only CommandRunner.
@Module
@InstallIn(SingletonComponent::class)
abstract class ShellModule {
    @Binds
    abstract fun commandRunner(impl: LibsuCommandRunner): CommandRunner
}

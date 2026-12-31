package com.theveloper.pixelplay.di

import com.theveloper.pixelplay.data.jam.FirebaseJamBackend
import com.theveloper.pixelplay.data.jam.JamBackend
import com.theveloper.pixelplay.data.jam.UnconfiguredJamBackend
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object JamModule {

    @Provides
    @Singleton
    fun provideJamBackend(
        firebase: FirebaseJamBackend,
        unconfigured: UnconfiguredJamBackend,
    ): JamBackend = if (firebase.isConfigured) firebase else unconfigured
}

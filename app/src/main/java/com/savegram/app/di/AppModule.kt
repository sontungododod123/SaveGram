package com.savegram.app.di

import android.content.Context
import androidx.room.Room
import com.savegram.app.BuildConfig
import com.savegram.app.data.MediaRepositoryImpl
import com.savegram.app.data.PageRepositoryImpl
import com.savegram.app.data.account.AccountRepositoryImpl
import com.savegram.app.data.db.AppDatabase
import com.savegram.app.data.db.DownloadDao
import com.savegram.app.data.db.PageDao
import com.savegram.app.data.download.DownloadRepositoryImpl
import com.savegram.app.data.extractor.InstagramApi
import com.savegram.app.data.extractor.TikTokApi
import com.savegram.app.data.net.Http
import com.savegram.app.data.net.SessionCookieJar
import com.savegram.app.data.net.homeUrl
import com.savegram.app.data.settings.SettingsStore
import com.savegram.app.data.update.AppUpdater
import com.savegram.app.domain.model.Platform
import com.savegram.app.domain.repository.AccountRepository
import com.savegram.app.domain.repository.DownloadRepository
import com.savegram.app.domain.repository.MediaRepository
import com.savegram.app.domain.repository.PageRepository
import com.savegram.app.domain.repository.SettingsRepository
import com.savegram.app.domain.repository.SocialRepository
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton
import okhttp3.OkHttpClient
import retrofit2.Retrofit

@Module
@InstallIn(SingletonComponent::class)
internal object ProvideModule {
    @Provides @Singleton
    fun database(@ApplicationContext context: Context): AppDatabase =
        Room.databaseBuilder(context, AppDatabase::class.java, "savegram.db").build()

    @Provides
    fun downloads(db: AppDatabase): DownloadDao = db.downloads()

    @Provides
    fun pages(db: AppDatabase): PageDao = db.pages()

    @Provides @Singleton
    fun client(jar: SessionCookieJar): OkHttpClient = Http.client(jar)

    @Provides @Singleton
    fun updater(@ApplicationContext context: Context, client: OkHttpClient) =
        AppUpdater(context, client, BuildConfig.UPDATE_URL, BuildConfig.VERSION_CODE.toLong())

    @Provides @Singleton
    fun instagram(client: OkHttpClient): InstagramApi = retrofit(client, Platform.INSTAGRAM).create(InstagramApi::class.java)

    @Provides @Singleton
    fun tiktok(client: OkHttpClient): TikTokApi = retrofit(client, Platform.TIKTOK).create(TikTokApi::class.java)

    private fun retrofit(client: OkHttpClient, platform: Platform) =
        Retrofit.Builder().baseUrl(platform.homeUrl).client(client).build()
}

@Module
@InstallIn(SingletonComponent::class)
internal interface BindModule {
    @Binds fun media(impl: MediaRepositoryImpl): MediaRepository
    @Binds fun social(impl: MediaRepositoryImpl): SocialRepository
    @Binds fun downloads(impl: DownloadRepositoryImpl): DownloadRepository
    @Binds fun settings(impl: SettingsStore): SettingsRepository
    @Binds fun pages(impl: PageRepositoryImpl): PageRepository
    @Binds fun accounts(impl: AccountRepositoryImpl): AccountRepository
}

package com.instaflow.hasyim56.di

import android.content.Context
import androidx.room.Room
import androidx.work.WorkManager
import com.instaflow.hasyim56.BuildConfig
import com.instaflow.hasyim56.capacitor.hasyim56.Hasyim56ChaquopyRuntime
import com.instaflow.hasyim56.capacitor.hasyim56.Hasyim56InstaloaderBridge
import com.instaflow.hasyim56.capacitor.hasyim56.Hasyim56LocalMediaEngine
import com.instaflow.hasyim56.capacitor.hasyim56.Hasyim56StorageManager
import com.instaflow.hasyim56.core.database.DownloadHistoryDao
import com.instaflow.hasyim56.core.database.InstaFlowDatabase
import com.instaflow.hasyim56.core.media.AndroidLocalFileInspector
import com.instaflow.hasyim56.core.network.InstaFlowApi
import com.instaflow.hasyim56.data.repository.MediaRepositoryImpl
import com.instaflow.hasyim56.domain.duplicate.DuplicateContentDetector
import com.instaflow.hasyim56.domain.repository.MediaRepository
import com.instaflow.hasyim56.floating.AndroidDownloadManagerGateway
import com.instaflow.hasyim56.floating.ClipboardLinkHandler
import com.instaflow.hasyim56.floating.DownloadGateway
import com.instaflow.hasyim56.floating.DownloadStateManager
import com.instaflow.hasyim56.floating.MediaDownloadHandler
import com.instaflow.hasyim56.floating.OverlayPermissionManager
import com.instaflow.hasyim56.floating.SocialLinkDetector
import com.instaflow.hasyim56.subtitle.SubtitleJobManager
import com.instaflow.hasyim56.subtitle.SubtitleManager
import com.instaflow.hasyim56.subtitle.audio.AudioExtractor
import com.instaflow.hasyim56.subtitle.export.SubtitleExporter
import com.instaflow.hasyim56.subtitle.ffmpeg.FFmpegProcessor
import com.instaflow.hasyim56.subtitle.model.ModelManager
import com.instaflow.hasyim56.subtitle.translation.AndroidTranslationEnvironment
import com.instaflow.hasyim56.subtitle.translation.MlKitTranslationEngine
import com.instaflow.hasyim56.subtitle.translation.TranslationEngine
import com.instaflow.hasyim56.subtitle.tinyasr.TinyAsrEngine
import com.instaflow.hasyim56.subtitle.whisper.WhisperEngine
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.Retrofit
import java.util.concurrent.TimeUnit
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object NetworkAndStorageModule {

    @Provides
    @Singleton
    fun provideJson(): Json = Json {
        ignoreUnknownKeys = true
        isLenient = false
        encodeDefaults = true
    }

    @Provides
    @Singleton
    fun provideOkHttpClient(): OkHttpClient {
        val builder = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(45, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .callTimeout(180, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)

        if (BuildConfig.DEBUG) {
            builder.addInterceptor(
                HttpLoggingInterceptor().apply {
                    level = HttpLoggingInterceptor.Level.BASIC
                    redactHeader("Authorization")
                    redactHeader("Cookie")
                }
            )
        }
        return builder.build()
    }

    @Provides
    @Singleton
    fun provideRetrofit(client: OkHttpClient, json: Json): Retrofit =
        Retrofit.Builder()
            .baseUrl(BuildConfig.API_BASE_URL)
            .client(client)
            .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
            .build()

    @Provides
    @Singleton
    fun provideInstaFlowApi(retrofit: Retrofit): InstaFlowApi =
        retrofit.create(InstaFlowApi::class.java)

    @Provides
    @Singleton
    fun provideDatabase(@ApplicationContext context: Context): InstaFlowDatabase =
        Room.databaseBuilder(context, InstaFlowDatabase::class.java, "instaflow.db")
            .addMigrations(InstaFlowDatabase.MIGRATION_1_2, InstaFlowDatabase.MIGRATION_2_3)
            .fallbackToDestructiveMigration()
            .build()

    @Provides
    fun provideHistoryDao(db: InstaFlowDatabase): DownloadHistoryDao = db.downloadHistoryDao()

    @Provides
    @Singleton
    fun provideWorkManager(@ApplicationContext context: Context): WorkManager =
        WorkManager.getInstance(context)

    @Provides
    @Singleton
    fun provideHasyim56StorageManager(@ApplicationContext context: Context): Hasyim56StorageManager =
        Hasyim56StorageManager(context)

    @Provides
    @Singleton
    fun provideHasyim56LocalMediaEngine(@ApplicationContext context: Context): Hasyim56LocalMediaEngine =
        Hasyim56LocalMediaEngine(
            appContext = context,
            pythonBridge = Hasyim56ChaquopyRuntime,
            instaloaderBridge = Hasyim56InstaloaderBridge
        )

    @Provides
    @Singleton
    fun provideWhisperModelManager(
        @ApplicationContext context: Context,
        okHttpClient: OkHttpClient
    ): ModelManager = ModelManager(context, okHttpClient)

    @Provides
    @Singleton
    fun provideSubtitleAudioExtractor(@ApplicationContext context: Context): AudioExtractor =
        AudioExtractor(context)

    @Provides
    @Singleton
    fun provideWhisperEngine(): WhisperEngine = WhisperEngine()

    @Provides
    @Singleton
    fun provideTinyAsrEngine(): TinyAsrEngine = TinyAsrEngine()

    @Provides
    @Singleton
    fun provideTranslationEngine(
        @ApplicationContext context: Context
    ): TranslationEngine = MlKitTranslationEngine(
        environment = AndroidTranslationEnvironment(context)
    )

    @Provides
    @Singleton
    fun provideSubtitleExporter(
        @ApplicationContext context: Context,
        storageManager: Hasyim56StorageManager
    ): SubtitleExporter = SubtitleExporter(context, storageManager)

    @Provides
    @Singleton
    fun provideFFmpegProcessor(@ApplicationContext context: Context): FFmpegProcessor =
        FFmpegProcessor(context)

    @Provides
    @Singleton
    fun provideSubtitleManager(
        @ApplicationContext context: Context,
        modelManager: ModelManager,
        audioExtractor: AudioExtractor,
        whisperEngine: WhisperEngine,
        tinyAsrEngine: TinyAsrEngine,
        translationEngine: TranslationEngine,
        subtitleExporter: SubtitleExporter,
        ffmpegProcessor: FFmpegProcessor,
        storageManager: Hasyim56StorageManager
    ): SubtitleManager = SubtitleManager(
        modelManager = modelManager,
        audioExtractor = audioExtractor,
        whisperEngine = whisperEngine,
        translationEngine = translationEngine,
        subtitleExporter = subtitleExporter,
        ffmpegProcessor = ffmpegProcessor,
        storageManager = storageManager,
        appContext = context,
        tinyAsrEngine = tinyAsrEngine
    )

    @Provides
    @Singleton
    fun provideSubtitleJobManager(
        workManager: WorkManager,
        subtitleManager: SubtitleManager,
        modelManager: ModelManager
    ): SubtitleJobManager = SubtitleJobManager(
        workManager = workManager,
        subtitleManager = subtitleManager,
        modelManager = modelManager
    )

    @Provides
    @Singleton
    fun provideSocialLinkDetector(): SocialLinkDetector = SocialLinkDetector()

    @Provides
    @Singleton
    fun provideOverlayPermissionManager(
        @ApplicationContext context: Context
    ): OverlayPermissionManager = OverlayPermissionManager(context)

    @Provides
    @Singleton
    fun provideClipboardLinkHandler(
        @ApplicationContext context: Context,
        detector: SocialLinkDetector
    ): ClipboardLinkHandler = ClipboardLinkHandler(context, detector)

    @Provides
    @Singleton
    fun provideDownloadStateManager(): DownloadStateManager = DownloadStateManager()

    @Provides
    @Singleton
    fun provideDownloadGateway(
        @ApplicationContext context: Context
    ): DownloadGateway = AndroidDownloadManagerGateway(context)

    @Provides
    @Singleton
    fun provideMediaDownloadHandler(
        stateManager: DownloadStateManager,
        gateway: DownloadGateway
    ): MediaDownloadHandler = MediaDownloadHandler(
        stateManager = stateManager,
        gateway = gateway
    )

    @Provides
    @Singleton
    fun provideFloatingPopupMediaController(
        repository: MediaRepository,
        preferencesStore: com.instaflow.hasyim56.core.datastore.UserPreferencesStore,
        stateManager: DownloadStateManager,
        downloadHandler: MediaDownloadHandler,
        detector: SocialLinkDetector
    ): com.instaflow.hasyim56.floating.FloatingPopupMediaController =
        com.instaflow.hasyim56.floating.FloatingPopupMediaController(
            repository = repository,
            preferencesStore = preferencesStore,
            stateManager = stateManager,
            directDownloadHandler = downloadHandler,
            linkDetector = detector
        )

    @Provides
    @Singleton
    fun provideAppRepositoryMetadata(): com.instaflow.hasyim56.core.update.AppRepositoryMetadata =
        com.instaflow.hasyim56.core.update.AppRepositoryMetadata.fromBuildConfig()

    @Provides
    @Singleton
    fun provideUpdateCacheStore(
        @ApplicationContext context: Context,
        json: Json
    ): com.instaflow.hasyim56.core.update.UpdateCacheStore =
        com.instaflow.hasyim56.core.update.SharedPrefsUpdateCacheStore(context = context, json = json)

    @Provides
    @Singleton
    fun provideGitHubUpdateChecker(
        metadata: com.instaflow.hasyim56.core.update.AppRepositoryMetadata,
        okHttpClient: OkHttpClient,
        cacheStore: com.instaflow.hasyim56.core.update.UpdateCacheStore,
        json: Json
    ): com.instaflow.hasyim56.core.update.GitHubUpdateChecker =
        com.instaflow.hasyim56.core.update.GitHubUpdateChecker(
            metadata = metadata,
            baseHttpClient = okHttpClient,
            cacheStore = cacheStore,
            json = json
        )

    @Provides
    @Singleton
    fun provideDuplicateContentDetector(
        @ApplicationContext context: Context
    ): DuplicateContentDetector = DuplicateContentDetector(
        fileInspector = AndroidLocalFileInspector(context)
    )
}

@Module
@InstallIn(SingletonComponent::class)
abstract class RepositoryModule {
    @Binds
    @Singleton
    abstract fun bindMediaRepository(impl: MediaRepositoryImpl): MediaRepository
}

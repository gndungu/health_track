package com.healthtrack.app.di

import android.content.Context
import androidx.room.Room
import com.healthtrack.app.BuildConfig
import com.healthtrack.app.data.local.ActivityDao
import com.healthtrack.app.data.local.AppDatabase
import com.healthtrack.app.data.local.BloodPressureDao
import com.healthtrack.app.data.local.GlucoseDao
import com.healthtrack.app.data.local.Hba1cDao
import com.healthtrack.app.data.local.RecordsDao
import com.healthtrack.app.data.remote.ApiService
import com.healthtrack.app.data.remote.AuthInterceptor
import com.healthtrack.app.data.remote.AuthRefreshService
import com.healthtrack.app.data.remote.TokenAuthenticator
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
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import java.util.concurrent.TimeUnit
import javax.inject.Qualifier
import javax.inject.Singleton

@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class RefreshClient

@Module
@InstallIn(SingletonComponent::class)
object AppModule {

    @Provides
    @Singleton
    fun provideDatabase(@ApplicationContext context: Context): AppDatabase =
        Room.databaseBuilder(context, AppDatabase::class.java, "healthtrack.db")
            .addMigrations(AppDatabase.MIGRATION_1_2)
            .build()

    @Provides fun provideGlucoseDao(db: AppDatabase): GlucoseDao = db.glucoseDao()
    @Provides fun provideBpDao(db: AppDatabase): BloodPressureDao = db.bloodPressureDao()
    @Provides fun provideActivityDao(db: AppDatabase): ActivityDao = db.activityDao()
    @Provides fun provideHba1cDao(db: AppDatabase): Hba1cDao = db.hba1cDao()
    @Provides fun provideRecordsDao(db: AppDatabase): RecordsDao = db.recordsDao()

    @Provides
    @Singleton
    fun provideJson(): Json = Json {
        ignoreUnknownKeys = true
        explicitNulls = false
        encodeDefaults = true
    }

    private fun logging() = HttpLoggingInterceptor().apply {
        // Never log bodies in release builds: they contain health data and passwords.
        level = if (BuildConfig.DEBUG) HttpLoggingInterceptor.Level.BASIC
        else HttpLoggingInterceptor.Level.NONE
    }

    /** Plain client for the token refresh call (no authenticator → no loops). */
    @Provides
    @Singleton
    @RefreshClient
    fun provideRefreshClient(): OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .addInterceptor(logging())
        .build()

    @Provides
    @Singleton
    fun provideRefreshService(@RefreshClient client: OkHttpClient, json: Json): AuthRefreshService =
        Retrofit.Builder()
            .baseUrl(BuildConfig.BASE_URL)
            .client(client)
            .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
            .build()
            .create(AuthRefreshService::class.java)

    @Provides
    @Singleton
    fun provideOkHttp(
        authInterceptor: AuthInterceptor,
        authenticator: TokenAuthenticator,
    ): OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .addInterceptor(authInterceptor)
        .authenticator(authenticator)
        .addInterceptor(logging())
        .build()

    @Provides
    @Singleton
    fun provideApi(client: OkHttpClient, json: Json): ApiService =
        Retrofit.Builder()
            .baseUrl(BuildConfig.BASE_URL)
            .client(client)
            .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
            .build()
            .create(ApiService::class.java)
}

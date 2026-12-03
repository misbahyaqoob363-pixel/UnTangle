package com.untangle.app.di

import android.content.Context
import androidx.room.Room
import com.untangle.app.data.local.db.AdvisorDao
import com.untangle.app.data.local.db.AnalysisDao
import com.untangle.app.data.local.db.AppDatabase
import com.untangle.app.data.local.db.VectorDao
import com.untangle.app.data.local.prefs.UserPreferencesRepository
import com.untangle.app.data.remote.TangleApiService
import com.untangle.app.data.remote.TangleAuthApi
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import java.util.concurrent.TimeUnit
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object AppModule {

    @Provides
    @Singleton
    fun provideJson(): Json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
        encodeDefaults = true
    }

    @Provides
    @Singleton
    fun provideDynamicBaseUrlInterceptor(
        prefs: UserPreferencesRepository
    ): Interceptor = Interceptor { chain ->
        val original = chain.request()
        val (configuredUrl, uid) = runBlocking {
            prefs.apiBaseUrl.first() to prefs.userId.first()
        }
        val targetBase = configuredUrl.toHttpUrlOrNull()
        val reqBuilder = original.newBuilder().header("X-User-Id", uid)
        if (targetBase != null) {
            val newUrl = original.url.newBuilder()
                .scheme(targetBase.scheme)
                .host(targetBase.host)
                .port(targetBase.port)
                .build()
            reqBuilder.url(newUrl)
        }
        chain.proceed(reqBuilder.build())
    }

    @Provides
    @Singleton
    fun provideOkHttpClient(dynamicBaseUrlInterceptor: Interceptor): OkHttpClient {
        val logging = HttpLoggingInterceptor().apply {
            level = HttpLoggingInterceptor.Level.BASIC
        }
        return OkHttpClient.Builder()
            .addInterceptor(dynamicBaseUrlInterceptor)
            .addInterceptor(logging)
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(180, TimeUnit.SECONDS)
            .writeTimeout(90, TimeUnit.SECONDS)
            .build()
    }

    @Provides
    @Singleton
    fun provideRetrofit(okHttpClient: OkHttpClient, json: Json): Retrofit {
        return Retrofit.Builder()
            .baseUrl(UserPreferencesRepository.DEFAULT_API_URL)
            .client(okHttpClient)
            .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
            .build()
    }

    @Provides
    @Singleton
    fun provideApiService(retrofit: Retrofit): TangleApiService =
        retrofit.create(TangleApiService::class.java)

    @Provides
    @Singleton
    fun provideAuthApi(retrofit: Retrofit): TangleAuthApi =
        retrofit.create(TangleAuthApi::class.java)

    @Provides
    @Singleton
    fun provideDatabase(@ApplicationContext context: Context): AppDatabase {
        return Room.databaseBuilder(
            context,
            AppDatabase::class.java,
            "untangle_db"
        ).fallbackToDestructiveMigration().build()
    }

    @Provides
    fun provideAnalysisDao(db: AppDatabase): AnalysisDao = db.analysisDao()

    @Provides
    fun provideAdvisorDao(db: AppDatabase): AdvisorDao = db.advisorDao()

    @Provides
    fun provideVectorDao(db: AppDatabase): VectorDao = db.vectorDao()
}

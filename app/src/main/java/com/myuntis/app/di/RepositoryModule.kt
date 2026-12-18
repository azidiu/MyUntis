package com.myuntis.app.di

import android.content.Context
import com.myuntis.app.data.local.DataStoreManager
import com.myuntis.app.data.network.ClassicWriteClient
import com.myuntis.app.data.network.UntisApiService
import com.myuntis.app.data.repository.AuthRepository
import com.myuntis.app.data.repository.BoardFileHelper
import com.myuntis.app.data.repository.ClassRegRepository
import com.myuntis.app.data.repository.ExamRepository
import com.myuntis.app.data.repository.GradesRepository
import com.myuntis.app.data.repository.HomeworkRepository
import com.myuntis.app.data.repository.MessagesRepository
import com.myuntis.app.data.repository.SessionManager
import com.myuntis.app.data.repository.TimetableRepository
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object RepositoryModule {

    @Provides @Singleton
    fun provideAuthRepository(
        api: UntisApiService,
        ds: DataStoreManager,
        classicWriteClient: ClassicWriteClient
    ): AuthRepository = AuthRepository(api, ds, classicWriteClient)

    @Provides @Singleton
    fun provideTimetableRepository(
        api: UntisApiService, ds: DataStoreManager, sessionManager: SessionManager
    ): TimetableRepository = TimetableRepository(api, ds, sessionManager)

    @Provides @Singleton
    fun provideHomeworkRepository(
        api: UntisApiService, ds: DataStoreManager, sessionManager: SessionManager
    ): HomeworkRepository = HomeworkRepository(api, ds, sessionManager)

    @Provides @Singleton
    fun provideGradesRepository(
        api: UntisApiService,
        ds: DataStoreManager,
        sessionManager: SessionManager,
        classicWriteClient: ClassicWriteClient,
        timetableRepository: TimetableRepository,
        @ApplicationContext context: Context
    ): GradesRepository = GradesRepository(
        api, ds, sessionManager, classicWriteClient, timetableRepository, context
    )

    @Provides @Singleton
    fun provideClassRegRepository(
        api: UntisApiService, ds: DataStoreManager, sessionManager: SessionManager
    ): ClassRegRepository = ClassRegRepository(api, ds, sessionManager)

    @Provides @Singleton
    fun provideExamRepository(
        api: UntisApiService, ds: DataStoreManager, sessionManager: SessionManager
    ): ExamRepository = ExamRepository(api, ds, sessionManager)

    @Provides @Singleton
    fun provideMessagesRepository(
        api: UntisApiService,
        ds: DataStoreManager,
        sessionManager: SessionManager,
        fileHelper: BoardFileHelper,
        classicWriteClient: ClassicWriteClient,
        @ApplicationContext context: Context
    ): MessagesRepository = MessagesRepository(
        api, ds, sessionManager, fileHelper, classicWriteClient, context
    )
}
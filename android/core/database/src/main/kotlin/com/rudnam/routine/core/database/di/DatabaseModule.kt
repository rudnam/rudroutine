package com.rudnam.routine.core.database.di

import android.content.Context
import androidx.room.Room
import com.rudnam.routine.core.database.RoutineDatabase
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {
    @Provides
    @Singleton
    fun database(@ApplicationContext context: Context): RoutineDatabase =
        Room.databaseBuilder(context, RoutineDatabase::class.java, "routines.db")
            .addMigrations(RoutineDatabase.MIGRATION_1_2)
            .build()

    @Provides
    fun routineDao(db: RoutineDatabase) = db.routineDao()
}

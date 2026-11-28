package com.rudnam.routine.core.data.di

import com.rudnam.routine.core.data.repository.AuthRepository
import com.rudnam.routine.core.data.repository.RoutineRepository
import com.rudnam.routine.core.data.repository.ServerAuthRepository
import com.rudnam.routine.core.data.repository.ServerRoutineRepository
import com.rudnam.routine.core.data.repository.ServerUserRepository
import com.rudnam.routine.core.data.repository.UserRepository
import com.rudnam.routine.core.data.sync.OutboxScheduler
import com.rudnam.routine.core.data.sync.WorkManagerOutboxScheduler
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

@Module
@InstallIn(SingletonComponent::class)
internal interface DataModule {
    @Binds
    fun routineRepository(impl: ServerRoutineRepository): RoutineRepository

    @Binds
    fun userRepository(impl: ServerUserRepository): UserRepository

    @Binds
    fun authRepository(impl: ServerAuthRepository): AuthRepository

    @Binds
    fun outboxScheduler(impl: WorkManagerOutboxScheduler): OutboxScheduler
}

package com.rudnam.routine

import android.content.Context
import com.rudnam.routine.core.data.repository.RoutineRepository
import com.rudnam.routine.core.datastore.SessionStore
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent

/** What the widget and the reminders' receivers reach, outside any screen. */
@EntryPoint
@InstallIn(SingletonComponent::class)
interface AppEntryPoint {
    fun routines(): RoutineRepository

    fun session(): SessionStore
}

fun Context.app(): AppEntryPoint = EntryPointAccessors.fromApplication(applicationContext, AppEntryPoint::class.java)

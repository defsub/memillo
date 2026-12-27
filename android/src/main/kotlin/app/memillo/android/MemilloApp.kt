// Copyright 2026 defsub
// SPDX-License-Identifier: AGPL-3.0-or-later

package app.memillo.android

import android.app.Application
import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import app.memillo.shared.Core
import app.memillo.shared.Session
import app.memillo.shared.notes.Place
import app.memillo.shared.openAndroidCore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.launch

/** Has the one [Core], for the screens as for the widget, the tile and the reminders, which may start the app without any. */
class MemilloApp : Application() {
    /** For work that outlives a screen. */
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val opening: Deferred<Core> = scope.async(Dispatchers.IO, CoroutineStart.LAZY) {
        openAndroidCore(this@MemilloApp, CoroutineScope(SupervisorJob() + Dispatchers.Default))
    }

    /** Whether the app is in front. */
    var active = false
        private set

    /** What the widgets show now, so as not to draw them again for nothing. */
    private var shown: List<Any>? = null

    /** The core, once the notes are read from the disk. */
    suspend fun core(): Core = opening.await()

    override fun onCreate() {
        super.onCreate()
        Alarms.setUp(this)
        Background.setUp(this)
        ProcessLifecycleOwner.get().lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStart(owner: LifecycleOwner) = begin()
            override fun onStop(owner: LifecycleOwner) = end()
        })
        scope.launch {
            val core = runCatching { core() }.getOrNull() ?: return@launch // MainActivity tells
            getSystemService(ConnectivityManager::class.java).registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) = core.sync.reconnected()
            })
            launch { core.account.session.collect { if (it == Session.Open && active) core.sync.start() } }
            // At once, and then not more often than twice a second.
            combine(core.sync.state, core.account.session) { _, _ -> }.conflate().collect {
                tellOthers()
                delay(500)
            }
        }
    }

    private fun begin() {
        active = true
        scope.launch {
            val core = runCatching { core() }.getOrNull() ?: return@launch
            if (active && core.account.session.value == Session.Open) core.sync.start()
        }
    }

    private fun end() {
        active = false
        scope.launch {
            val core = runCatching { core() }.getOrNull() ?: return@launch
            if (!active) core.sync.stop()
            settle()
        }
    }

    /** After a change while no screen is open: it's saved, shown where it matters, and sent when there's a connection. */
    suspend fun settle() {
        val core = core()
        core.saved()
        tellOthers()
        if (!active && core.sync.state.value.unsent > 0) Background.send(this)
    }

    /** Has the reminders and the widgets be as the notes are now. */
    suspend fun tellOthers() {
        val core = core()
        Alarms.update(this, core)
        val now = core.lists().map { card -> listOf(card.note.id, card.note.title, card.member.color, card.open.map { it.item.id to it.item.text }) }
        if (now == shown) return
        shown = now
        ListWidget.updateAll(this)
    }
}

val Context.memillo: MemilloApp get() = applicationContext as MemilloApp

/** The lists on the home screen, in its order. */
fun Core.lists() = notes.shelf(sync.state.value, Place.Home).run { pinned + others }.filter { it.note.kind == app.memillo.shared.model.Kind.List }

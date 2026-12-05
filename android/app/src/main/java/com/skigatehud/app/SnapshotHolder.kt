package com.skigatehud.app

import com.skigatehud.core.RunSnapshot
import java.util.concurrent.atomic.AtomicReference

/** Hands the latest immutable simulation snapshot from the UI thread to GL threads. */
class SnapshotHolder(initial: RunSnapshot) {
    private val ref = AtomicReference(initial)
    fun get(): RunSnapshot = ref.get()
    fun set(value: RunSnapshot) = ref.set(value)
}

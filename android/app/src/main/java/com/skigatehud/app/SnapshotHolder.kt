package com.skigatehud.app

import com.skigatehud.core.TreadmillSnapshot
import java.util.concurrent.atomic.AtomicReference

/** Hands the latest immutable treadmill snapshot from the UI thread to the GL threads. */
class SnapshotHolder(initial: TreadmillSnapshot) {
    private val ref = AtomicReference(initial)
    fun get(): TreadmillSnapshot = ref.get()
    fun set(value: TreadmillSnapshot) = ref.set(value)
}

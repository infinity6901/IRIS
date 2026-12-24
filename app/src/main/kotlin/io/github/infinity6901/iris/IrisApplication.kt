package io.github.infinity6901.iris

import android.app.Application

class IrisApplication : Application() {
    val controller = TrackingSessionController()
}

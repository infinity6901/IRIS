package io.github.infinity6901.iris

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.camera.core.CameraSelector
import androidx.camera.core.CameraState
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.LiveData
import androidx.lifecycle.Observer
import io.github.infinity6901.iris.core.CameraFault
import io.github.infinity6901.iris.core.CameraHost
import io.github.infinity6901.iris.core.CameraSignals
import io.github.infinity6901.iris.core.TrackingEvent
import java.util.concurrent.Executors

class ServiceCameraHost(private val context: Context) : CameraHost {
    override fun start(session: Long) {
        val intent = Intent(context, CameraService::class.java).putExtra(CameraService.EXTRA_SESSION, session)
        ContextCompat.startForegroundService(context, intent)
    }

    override fun stop(session: Long) {
        context.stopService(Intent(context, CameraService::class.java))
    }
}

/** Owns the camera for one session. Frames are counted and released, never stored. */
class CameraService : LifecycleService() {
    private val app get() = application as IrisApplication
    private val main = Handler(Looper.getMainLooper())
    private val analyzerThread = Executors.newSingleThreadExecutor()
    private val signals = CameraSignals()

    private var session: Long? = null
    @Volatile
    private var destroyed = false
    private var tracker: FaceTracker? = null
    private var provider: ProcessCameraProvider? = null
    private var analysis: ImageAnalysis? = null
    private var cameraState: LiveData<CameraState>? = null
    private var observer: Observer<CameraState>? = null

    override fun onCreate() {
        super.onCreate()
        // Done here so a stop that arrives before onStartCommand cannot crash the app.
        try {
            startInForeground()
        } catch (_: RuntimeException) {
            foregroundRefused = true
        }
    }

    private var foregroundRefused = false

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        if (intent?.action == ACTION_STOP) {
            app.controller.submit(TrackingEvent.UserStop)
            // Covers a stale notification with no session behind it.
            if (session == null) stopSelf()
        } else if (session == null) {
            val requested = intent?.getLongExtra(EXTRA_SESSION, 0L) ?: 0L
            session = requested
            if (foregroundRefused) {
                app.controller.onCameraEvent(requested, TrackingEvent.StartFailed)
            } else {
                openCamera(requested)
            }
        }
        return START_NOT_STICKY
    }

    private fun openCamera(id: Long) {
        val future = ProcessCameraProvider.getInstance(this)
        future.addListener({
            if (destroyed) return@addListener
            try {
                val cameras = future.get()
                val useCase = ImageAnalysis.Builder()
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
                    .build()
                useCase.setAnalyzer(analyzerThread) { image ->
                    image.use { analyze(id, it) }
                }
                provider = cameras
                analysis = useCase
                val camera = cameras.bindToLifecycle(this, CameraSelector.DEFAULT_FRONT_CAMERA, useCase)
                val states = camera.cameraInfo.cameraState
                val watch = Observer<CameraState> { state ->
                    val fault = when (state.error?.type) {
                        null -> CameraFault.NONE
                        CameraState.ErrorType.RECOVERABLE -> CameraFault.RECOVERABLE
                        CameraState.ErrorType.CRITICAL -> CameraFault.CRITICAL
                    }
                    signals.onState(state.type == CameraState.Type.OPEN, fault)
                        ?.let { app.controller.onCameraEvent(id, it) }
                }
                cameraState = states
                observer = watch
                states.observe(this, watch)
            } catch (_: Exception) {
                app.controller.onCameraEvent(id, TrackingEvent.CameraFailure)
            }
        }, ContextCompat.getMainExecutor(this))
    }

    /** Runs on the analyzer thread. */
    private fun analyze(id: Long, image: ImageProxy) {
        app.countFrame()
        try {
            val active = tracker ?: FaceTracker(this) { sample ->
                main.post { if (!destroyed) app.showFace(sample) }
            }.also { tracker = it }
            active.analyze(image)
        } catch (e: Exception) {
            trackingFailed(id, e)
        } catch (e: LinkageError) {
            // The native library did not load on this device.
            trackingFailed(id, e)
        }
    }

    private fun trackingFailed(id: Long, cause: Throwable) {
        Log.e(TAG, "Face tracking failed", cause)
        main.post { app.controller.onCameraEvent(id, TrackingEvent.CameraFailure) }
    }

    override fun onDestroy() {
        destroyed = true
        observer?.let { cameraState?.removeObserver(it) }
        analysis?.let {
            it.clearAnalyzer()
            provider?.unbind(it)
        }
        analyzerThread.execute { tracker?.close() }
        analyzerThread.shutdown()
        app.showFace(null)
        session?.let(::reportClosed)
        super.onDestroy()
    }

    /** Waits for the camera to report closed, but never more than two seconds. */
    private fun reportClosed(id: Long) {
        val states = cameraState
        val controller = app.controller
        if (states == null) {
            main.post { controller.onCameraClosed(id) }
            return
        }
        var reported = false
        lateinit var closed: Observer<CameraState>
        val finish = Runnable {
            if (!reported) {
                reported = true
                states.removeObserver(closed)
                controller.onCameraClosed(id)
            }
        }
        closed = Observer { if (it.type == CameraState.Type.CLOSED) main.post(finish) }
        states.observeForever(closed)
        main.postDelayed(finish, CLOSE_TIMEOUT_MS)
    }

    private fun startInForeground() {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, getString(R.string.notification_channel), NotificationManager.IMPORTANCE_LOW),
        )
        val stop = PendingIntent.getService(
            this,
            0,
            Intent(this, CameraService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE,
        )
        val open = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE,
        )
        val notification: Notification = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(getString(R.string.notification_title))
            .setContentIntent(open)
            .addAction(0, getString(R.string.stop), stop)
            .setOngoing(true)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA
        } else {
            0
        }
        ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, type)
    }

    companion object {
        const val EXTRA_SESSION = "session"
        private const val TAG = "IrisCamera"
        const val ACTION_STOP = "io.github.infinity6901.iris.STOP"
        private const val CHANNEL = "tracking"
        private const val NOTIFICATION_ID = 1
        private const val CLOSE_TIMEOUT_MS = 2_000L
    }
}

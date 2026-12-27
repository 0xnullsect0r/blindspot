package dev.nullsect0r.blindspot.nav

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.lifecycleScope
import dev.nullsect0r.blindspot.App
import dev.nullsect0r.blindspot.MainActivity
import dev.nullsect0r.blindspot.R
import dev.nullsect0r.blindspot.core.avoid.OptionKind
import dev.nullsect0r.blindspot.core.nav.Alerter
import dev.nullsect0r.blindspot.core.nav.AlertLevel
import dev.nullsect0r.blindspot.core.nav.CameraAlert
import dev.nullsect0r.blindspot.core.nav.Fix
import dev.nullsect0r.blindspot.core.nav.Navigator
import dev.nullsect0r.blindspot.core.nav.PinAlert
import dev.nullsect0r.blindspot.core.nav.PinAlerter
import dev.nullsect0r.blindspot.core.nav.PinHit
import dev.nullsect0r.blindspot.core.avoid.Route
import dev.nullsect0r.blindspot.ghostkit.GhostKitLink
import dev.nullsect0r.blindspot.ghostkit.GhostKitText
import dev.nullsect0r.blindspot.ghostkit.Sighting
import dev.nullsect0r.blindspot.trips.TripLog
import dev.nullsect0r.blindspot.ui.Format
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Calendar

/**
 * Turn-by-turn and free drive in a location foreground service, so guidance and camera alerts
 * keep working with the screen off (alerts on the lock screen via the ongoing notification).
 * Leaving the route re-plans from the current fix with the same avoidance settings.
 */
class NavService : LifecycleService() {
    private val g get() = (application as App).graph
    private lateinit var loc: LocationSource
    private lateinit var voice: Voice
    private var navigator: Navigator? = null
    private val alerter = Alerter()
    /** Ghost Kit sightings on the route ahead: once per pin per trip. */
    private val pinAlerter = PinAlerter()
    private var pinHits: List<PinHit> = emptyList()
    private var pinRoute: Route? = null
    private var pinSource: List<Sighting>? = null
    private var trip: TripLog? = null
    private var rerouteJob: Job? = null
    private var lastReroute = 0L
    private var arrivedSpoken = false
    /** Via stops already reached (within 60 m), dropped from re-routes. */
    private val reached = HashSet<Int>()

    override fun onCreate() {
        super.onCreate()
        loc = LocationSource(this)
        voice = Voice(this)
        voice.init(onReady = { ok -> g.nav.noTts.value = !ok })
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        when (intent?.action) {
            ACTION_NAVIGATE -> startGuidance(free = false)
            ACTION_FREE_DRIVE -> startGuidance(free = true)
            ACTION_MUTE -> g.nav.muted.value = !g.nav.muted.value
            ACTION_STOP -> { stopAll(); return START_NOT_STICKY }
        }
        return START_STICKY
    }

    private fun startGuidance(free: Boolean) {
        ensureChannels(this)
        try {
            ServiceCompat.startForeground(this, NOTIF, buildNotification(getString(R.string.nav_notif_starting), null), ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION)
        } catch (e: SecurityException) {
            // Started while the app wasn't in front (Android refuses location there): stop quietly, never crash.
            android.util.Log.w("NavService", "foreground start refused", e); stopSelf(); return
        }
        val st = g.nav
        val opt = st.option.value
        if (!free && opt == null) { stopAll(); return }
        trip?.let { t -> lifecycleScope.launch { t.finish() } }
        alerter.reset(); arrivedSpoken = false; reached.clear()
        alerter.settings = g.settings.now.alerts()
        pinAlerter.reset(); pinAlerter.minLeadM = alerter.settings.farM; pinRoute = null; st.pinAlert.value = null
        voice.volume = g.settings.now.alertVolume
        if (free) {
            navigator = null
            st.mode.value = Mode.FREEDRIVE
            st.progress.value = null
        } else {
            navigator = Navigator(opt!!.route, opt.hits)
            android.util.Log.i("NavService", "navigating ${opt.kind}: ${opt.cameras} cameras, ${opt.route.points.size} points from ${opt.route.points.first()} to ${opt.route.points.last()}")
            st.mode.value = Mode.NAVIGATING
            opt.route.steps.firstOrNull()?.voice?.firstOrNull()?.let { say(it.text) }
        }
        trip = TripLog(g, if (free) "freedrive" else "navigate", if (free) null else st.destName.value?.let { getString(R.string.trip_title_to, it) }).also { t -> lifecycleScope.launch { t.start() } }
        st.gpsWaiting.value = true
        loc.start({ onFix(it) }, { st.satellites.value = it })
        dev.nullsect0r.blindspot.ghostkit.GhostKitLink.navStarted(this)
    }

    private fun onFix(f: Fix) {
        val st = g.nav
        st.gpsWaiting.value = false
        st.fix.value = f
        lifecycleScope.launch { trip?.onFix(f.pos, f.timeMs) }
        st.stops.value.forEachIndexed { i, s -> if (i > 0 && dev.nullsect0r.blindspot.core.geo.Geo.distance(s, f.pos) < 60) reached += i }
        val nav = navigator
        var alert: CameraAlert? = null
        if (nav == null) {
            alert = alerter.freeDrive(f, g.cameras.set.value.index)
        } else {
            val p = nav.update(f)
            st.progress.value = p
            p.speak?.let(::say)
            val unav = st.plan.value?.unavoidable?.map { it.camera.id }?.toSet() ?: emptySet()
            alert = alerter.onRoute(p.camerasAhead.map { it.first.camera to it.second }, unav)
            if (!p.offRoute) pinAlerter.onRoute(pinHitsFor(nav.route), p.alongM, f.speedMps, System.currentTimeMillis())?.let(::onPinAlert)
            st.pinAlert.value?.let { pa -> if (p.alongM > pa.alongM) st.pinAlert.value = null } // passed it
            if (p.arrived && !arrivedSpoken) {
                arrivedSpoken = true
                st.mode.value = Mode.ARRIVED
                lifecycleScope.launch { delay(4000); if (st.mode.value == Mode.ARRIVED) stopAll(keepState = true) }
            } else if (p.offRoute) reroute(f)
        }
        if (alert != null) onAlert(alert)
        updateNotification()
    }

    private fun onAlert(a: CameraAlert) {
        g.nav.alert.value = a
        val s = g.settings.now
        val quiet = s.alerts().quietAt(Calendar.getInstance().let { it.get(Calendar.HOUR_OF_DAY) * 60 + it.get(Calendar.MINUTE) })
        voice.haptic(strong = a.level == AlertLevel.NEAR)
        if (!quiet && !g.nav.muted.value) {
            voice.chime(s.alertSound)
            if (s.voiceOn) say(Format.alertSpeech(this, a, s.units), urgent = a.level == AlertLevel.NEAR)
        }
        lifecycleScope.launch { delay(8000); if (g.nav.alert.value === a) g.nav.alert.value = null }
    }

    /**
     * The route's Ghost Kit sightings, recomputed when the route (a re-route) or the sightings change. Empty without
     * Ghost Kit (no sightings) or with the setting off, so nothing alerts.
     */
    private fun pinHitsFor(route: Route): List<PinHit> {
        val sightings = if (g.settings.now.ghostKitPinAlerts) GhostKitLink.sightings.value else emptyList()
        if (route !== pinRoute || sightings !== pinSource) {
            pinHits = PinAlerter.hits(route.points, sightings.map { it.toPin() })
            pinRoute = route; pinSource = sightings
        }
        return pinHits
    }

    /** Same conventions as a camera alert (haptic, the alert sound, voice; quiet hours and mute respected). */
    private fun onPinAlert(a: PinAlert) {
        g.nav.pinAlert.value = a
        val s = g.settings.now
        val quiet = s.alerts().quietAt(Calendar.getInstance().let { it.get(Calendar.HOUR_OF_DAY) * 60 + it.get(Calendar.MINUTE) })
        voice.haptic(strong = false)
        if (!quiet && !g.nav.muted.value) {
            voice.chime(s.alertSound)
            if (s.voiceOn) say(GhostKitText.pinSpeech(this, a, s.units, System.currentTimeMillis()))
        }
        lifecycleScope.launch { delay(GhostKitLink.ALERT_SHOW_MS); if (g.nav.pinAlert.value === a) g.nav.pinAlert.value = null }
    }

    private fun say(text: String, urgent: Boolean = false) {
        if (g.nav.muted.value || !g.settings.now.voiceOn) return
        voice.speak(text, urgent)
    }

    private fun reroute(f: Fix) {
        if (rerouteJob?.isActive == true || System.currentTimeMillis() - lastReroute < 8000) return
        val st = g.nav
        val remaining = st.stops.value.withIndex().filter { it.index > 0 && (it.index !in reached || it.index == st.stops.value.lastIndex) }.map { it.value }.ifEmpty { return }
        lastReroute = System.currentTimeMillis()
        st.rerouting.value = true
        rerouteJob = lifecycleScope.launch {
            try {
                // Stops already passed are dropped: keep only those farther along than we are.
                val plan = g.routing.plan(listOf(f.pos) + remaining, g.cameras.loadedIndex(), g.settings.now.plan(), f.bearingDeg?.takeIf { (f.speedMps ?: 0.0) > 3 })
                val kind = st.option.value?.kind ?: OptionKind.FEWEST
                val opt = plan.option(kind) ?: plan.chosen
                st.plan.value = plan; st.option.value = opt
                navigator = Navigator(opt.route, opt.hits)
                android.util.Log.i("NavService", "re-routed from ${f.pos} heading ${f.bearingDeg} speed ${f.speedMps} wanted $kind: " + plan.options.joinToString { "${it.kind}:${it.cameras}" } + " unavoidable " + plan.unavoidable.map { it.reason } + " -> ${opt.kind}")
                say(getString(R.string.rerouted))
            } catch (e: Exception) {
                android.util.Log.w("NavService", "re-route failed", e) // tries again after the cool-down
            } finally {
                st.rerouting.value = false
            }
        }
    }

    private fun updateNotification() {
        val st = g.nav
        val p = st.progress.value
        val s = g.settings.now
        val title: String; val text: String?
        if (st.mode.value == Mode.FREEDRIVE) {
            title = getString(R.string.free_drive)
            text = st.alert.value?.let { Format.alertLine(this, it, s.units) } ?: getString(R.string.watching_cameras)
        } else if (p != null) {
            title = Format.distance(p.toManeuverM, s.units) + " · " + (p.next?.instruction ?: p.step.instruction)
            text = listOfNotNull(
                p.camerasAhead.firstOrNull()?.let { getString(R.string.next_camera_in, Format.distance(it.second, s.units)) },
                getString(R.string.eta_line, Format.duration(p.remainingS), Format.distance(p.remainingM, s.units)),
            ).joinToString(" · ")
        } else { title = getString(R.string.navigating); text = null }
        getSystemService(NotificationManager::class.java).notify(NOTIF, buildNotification(title, text))
    }

    private fun buildNotification(title: String, text: String?): Notification {
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java).setAction(MainActivity.ACTION_OPEN_NAV), PendingIntent.FLAG_IMMUTABLE)
        fun svc(a: String, rc: Int) = PendingIntent.getService(this, rc, Intent(this, NavService::class.java).setAction(a), PendingIntent.FLAG_IMMUTABLE)
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title).setContentText(text)
            .setContentIntent(open)
            .setOngoing(true).setOnlyAlertOnce(true).setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_NAVIGATION)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .addAction(0, if (g.nav.muted.value) getString(R.string.unmute) else getString(R.string.mute), svc(ACTION_MUTE, 1))
            .addAction(0, getString(R.string.end), svc(ACTION_STOP, 2))
            .build()
    }

    private fun stopAll(keepState: Boolean = false) {
        loc.stop()
        dev.nullsect0r.blindspot.ghostkit.GhostKitLink.navStopped(this)
        rerouteJob?.cancel()
        trip?.let { t -> g.scope.launch { t.finish() } }
        trip = null
        navigator = null
        if (!keepState) { g.nav.mode.value = if (g.nav.option.value != null) Mode.PREVIEW else Mode.IDLE }
        g.nav.progress.value = null
        g.nav.alert.value = null
        g.nav.pinAlert.value = null
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        loc.stop(); voice.shutdown()
        super.onDestroy()
    }

    companion object {
        const val ACTION_NAVIGATE = "dev.nullsect0r.blindspot.NAVIGATE"
        const val ACTION_FREE_DRIVE = "dev.nullsect0r.blindspot.FREE_DRIVE"
        const val ACTION_STOP = "dev.nullsect0r.blindspot.STOP"
        const val ACTION_MUTE = "dev.nullsect0r.blindspot.MUTE"
        const val CHANNEL = "navigation"
        const val NOTIF = 7

        fun ensureChannels(ctx: Context) {
            val nm = ctx.getSystemService(NotificationManager::class.java)
            if (nm.getNotificationChannel(CHANNEL) == null) nm.createNotificationChannel(NotificationChannel(CHANNEL, ctx.getString(R.string.channel_navigation), NotificationManager.IMPORTANCE_LOW).apply { lockscreenVisibility = Notification.VISIBILITY_PUBLIC })
        }

        fun send(ctx: Context, action: String) = ContextCompat.startForegroundService(ctx, Intent(ctx, NavService::class.java).setAction(action))
        fun stop(ctx: Context) = ctx.startService(Intent(ctx, NavService::class.java).setAction(ACTION_STOP))
    }
}


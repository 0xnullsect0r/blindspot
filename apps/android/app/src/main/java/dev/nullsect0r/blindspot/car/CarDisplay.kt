package dev.nullsect0r.blindspot.car

import android.app.Service
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Messenger
import android.util.Base64
import dev.nullsect0r.blindspot.App
import dev.nullsect0r.blindspot.BuildConfig
import dev.nullsect0r.blindspot.Graph
import dev.nullsect0r.blindspot.core.geo.Polyline
import dev.nullsect0r.blindspot.data.Units
import dev.nullsect0r.blindspot.nav.Mode as AppMode
import dev.nullsect0r.blindspot.nav.NavService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.InputStream
import java.io.OutputStream
import java.net.Inet4Address
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.CopyOnWriteArrayList

/**
 * The car-display hub (docs/spec/car-display.md, contract 1). Builds [NavState] from the app's
 * live state at 2 Hz and on change, fans it out to every transport, and turns [Command]s from
 * any transport into app actions. Transports: a local WebSocket (paired with a one-time code,
 * bound to the Wi-Fi/hotspot address only), in-process sinks, and a signature-protected bound service.
 */
object CarDisplay {
    const val PORT = 8724
    val code = MutableStateFlow(newCode())
    val clients = MutableStateFlow(0)
    val address = MutableStateFlow<String?>(null)
    private val sinks = CopyOnWriteArrayList<CarDisplaySink>()
    private var scope: CoroutineScope? = null
    private var server: WsServer? = null
    private var lastRouteId: String? = null
    private var lastRoute: String? = null

    fun newCode(): String = (100000 + SecureRandom().nextInt(900000)).toString()

    fun addSink(s: CarDisplaySink) { sinks += s; lastRoute?.let { s.onMessage(it) } }
    fun removeSink(s: CarDisplaySink) { sinks -= s }

    fun start(ctx: Context) {
        if (scope != null) return
        val g = (ctx.applicationContext as App).graph
        val sc = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        scope = sc
        val bind = lanAddress(ctx)
        address.value = bind?.hostAddress
        // Debug builds also listen on loopback so `adb forward` can reach the viewer in tests.
        val listen = if (BuildConfig.DEBUG) InetAddress.getByName("0.0.0.0") else bind
        server = listen?.let { WsServer(it, PORT, ctx) { cmd -> command(ctx, g, cmd) }.also { s -> s.start() } }
        sc.launch {
            while (isActive) {
                publish(g)
                delay(500)
            }
        }
    }

    fun stop() {
        scope?.coroutineContext?.get(kotlinx.coroutines.Job)?.cancel()
        scope = null
        server?.close(); server = null
        clients.value = 0
        address.value = null
    }

    private fun publish(g: Graph) {
        val st = g.nav
        val opt = st.option.value
        val routeId = opt?.let { it.kind.name + ":" + it.route.points.size + ":" + it.route.durationS.toInt() }
        if (routeId != null && routeId != lastRouteId && opt != null) {
            lastRouteId = routeId
            lastRoute = CarContract.encode(RouteMessage(routeId, Polyline.encode(opt.route.points), opt.kind.name.lowercase(), opt.cameras))
            broadcast(lastRoute!!)
        }
        val p = st.progress.value; val f = st.fix.value
        fun man(s: dev.nullsect0r.blindspot.core.avoid.Step?, d: Double?) = s?.let { Maneuver(it.type, it.modifier, d ?: 0.0, it.name ?: it.ref, it.exit, it.instruction) }
        val state = NavState(
            mode = when (st.mode.value) { AppMode.IDLE -> Mode.IDLE; AppMode.PREVIEW -> Mode.PREVIEW; AppMode.NAVIGATING -> Mode.NAVIGATING; AppMode.FREEDRIVE -> Mode.FREEDRIVE; AppMode.ARRIVED -> Mode.ARRIVED },
            next = man(p?.next ?: p?.step, p?.toManeuverM),
            then = man(p?.afterNext, null),
            lanes = p?.step?.lanes?.map { LaneInfo(it.indications, it.valid) } ?: emptyList(),
            remainingM = p?.remainingM, remainingS = p?.remainingS,
            eta = p?.let { System.currentTimeMillis() + (it.remainingS * 1000).toLong() },
            speedMps = f?.speedMps, speedLimitKmh = p?.speedLimitKmh,
            lat = f?.pos?.lat, lon = f?.pos?.lon, bearing = f?.bearingDeg,
            cameras = (p?.camerasAhead?.take(3)?.map { (h, d) -> CameraAlertInfo(d, h.camera.brand, st.plan.value?.unavoidable?.any { it.camera.id == h.camera.id } == true, h.camera.lat, h.camera.lon) })
                ?: listOfNotNull(st.alert.value?.let { CameraAlertInfo(it.distanceM, it.camera.brand, it.unavoidable, it.camera.lat, it.camera.lon) }),
            muted = st.muted.value,
            routeId = lastRouteId,
            units = if (g.settings.now.units == Units.IMPERIAL) "imperial" else "metric",
        )
        broadcast(CarContract.encode(state))
    }

    private fun broadcast(json: String) {
        sinks.forEach { runCatching { it.onMessage(json) } }
        server?.broadcast(json)
        BoundCarService.broadcast(json)
    }

    /** A command from any display. */
    fun command(ctx: Context, g: Graph, c: Command) {
        when (c) {
            Command.MUTE -> g.nav.muted.value = true
            Command.UNMUTE -> g.nav.muted.value = false
            Command.CANCEL_ROUTE -> NavService.stop(ctx)
            Command.START_NAVIGATION -> if (g.nav.option.value != null) NavService.send(ctx, NavService.ACTION_NAVIGATE)
            Command.START_FREE_DRIVE -> NavService.send(ctx, NavService.ACTION_FREE_DRIVE)
            Command.NEXT_OPTION -> g.nav.plan.value?.let { plan ->
                val opts = plan.options; val cur = opts.indexOfFirst { it.kind == g.nav.option.value?.kind }
                g.nav.option.value = opts[(cur + 1) % opts.size]
            }
            Command.RECENTER -> {}
        }
    }

    /** The Wi-Fi or hotspot IPv4 address; never mobile data. */
    private fun lanAddress(ctx: Context): InetAddress? {
        val cm = ctx.getSystemService(ConnectivityManager::class.java)
        cm.allNetworks.forEach { n ->
            val caps = cm.getNetworkCapabilities(n) ?: return@forEach
            if (caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI) || caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_ETHERNET)) {
                cm.getLinkProperties(n)?.linkAddresses?.map { it.address }?.firstOrNull { it is Inet4Address }?.let { return it }
            }
        }
        // Hotspot: the tethering interface isn't a "network"; look for the usual names.
        return java.net.NetworkInterface.getNetworkInterfaces().toList()
            .filter { it.isUp && (it.name.startsWith("wlan") || it.name.startsWith("ap") || it.name.startsWith("swlan")) }
            .flatMap { it.inetAddresses.toList() }.firstOrNull { it is Inet4Address && !it.isLoopbackAddress }
    }

    /** Minimal HTTP + WebSocket (RFC 6455, text frames) server for the LAN display and the debug viewer. */
    class WsServer(private val bind: InetAddress, private val port: Int, private val ctx: Context, private val onCommand: (Command) -> Unit) : Thread("car-ws") {
        private val ss = ServerSocket(port, 8, bind)
        private val socks = CopyOnWriteArrayList<Socket>()

        override fun run() {
            while (!ss.isClosed) {
                val s = runCatching { ss.accept() }.getOrNull() ?: break
                Thread { handle(s) }.apply { isDaemon = true }.start()
            }
        }

        private fun handle(s: Socket) = runCatching {
            s.soTimeout = 0
            val inp = s.getInputStream(); val out = s.getOutputStream()
            val head = readHead(inp)
            val line = head.lineSequence().first()
            val path = line.split(" ").getOrNull(1) ?: "/"
            val key = Regex("""(?i)Sec-WebSocket-Key:\s*(\S+)""").find(head)?.groupValues?.get(1)
            if (key == null) {
                // The debug viewer page (pairing happens in the page with the code).
                val html = ctx.assets.open("car/viewer.html").use { it.readBytes() }
                out.write("HTTP/1.1 200 OK\r\nContent-Type: text/html; charset=utf-8\r\nContent-Length: ${html.size}\r\nConnection: close\r\nCache-Control: no-store\r\n\r\n".toByteArray())
                out.write(html); out.flush(); s.close(); return@runCatching
            }
            val given = Regex("""[?&]code=(\d{6})""").find(path)?.groupValues?.get(1)
            if (given != code.value) {
                out.write("HTTP/1.1 403 Forbidden\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray()); s.close(); return@runCatching
            }
            val accept = Base64.encodeToString(MessageDigest.getInstance("SHA-1").digest((key + "258EAFA5-E914-47DA-95CA-C5AB0DC85B11").toByteArray()), Base64.NO_WRAP)
            out.write("HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Accept: $accept\r\n\r\n".toByteArray()); out.flush()
            socks += s; clients.value = socks.size
            send(s, CarContract.json.encodeToString(Message.serializer(), Message.Hello("Blindspot", BuildConfig.VERSION_NAME)))
            lastRoute?.let { send(s, it) }
            while (true) {
                val msg = readFrame(inp) ?: break
                runCatching { (CarContract.decode(msg) as? Message.Cmd)?.command?.let { Handler(Looper.getMainLooper()).post { onCommand(it) } } }
            }
            socks -= s; clients.value = socks.size; s.close()
        }.onFailure { runCatching { socks -= s; clients.value = socks.size; s.close() } }

        fun broadcast(text: String) = socks.forEach { s -> runCatching { send(s, text) }.onFailure { socks -= s; clients.value = socks.size } }

        private fun send(s: Socket, text: String) = synchronized(s) {
            val b = text.toByteArray(); val o: OutputStream = s.getOutputStream()
            o.write(0x81)
            when {
                b.size < 126 -> o.write(b.size)
                b.size < 65536 -> { o.write(126); o.write(b.size shr 8); o.write(b.size and 0xff) }
                else -> { o.write(127); for (i in 7 downTo 0) o.write(((b.size.toLong() shr (8 * i)) and 0xff).toInt()) }
            }
            o.write(b); o.flush()
        }

        private fun readHead(i: InputStream): String {
            val sb = StringBuilder()
            while (!sb.endsWith("\r\n\r\n") && sb.length < 8192) { val c = i.read(); if (c < 0) break; sb.append(c.toChar()) }
            return sb.toString()
        }

        private fun readFrame(i: InputStream): String? {
            val b0 = i.read(); if (b0 < 0) return null
            val b1 = i.read(); if (b1 < 0) return null
            val op = b0 and 0x0f
            var len = (b1 and 0x7f).toLong()
            if (len == 126L) len = ((i.read() shl 8) or i.read()).toLong() else if (len == 127L) { len = 0; repeat(8) { len = (len shl 8) or i.read().toLong() } }
            if (len > 65536) return null
            val mask = if (b1 and 0x80 != 0) ByteArray(4).also { readFully(i, it) } else null
            val data = ByteArray(len.toInt()); readFully(i, data)
            if (mask != null) for (k in data.indices) data[k] = (data[k].toInt() xor mask[k % 4].toInt()).toByte()
            return when (op) { 0x8 -> null; 0x1 -> String(data); else -> "" }
        }

        private fun readFully(i: InputStream, b: ByteArray) {
            var n = 0
            while (n < b.size) { val r = i.read(b, n, b.size - n); if (r < 0) throw java.io.EOFException(); n += r }
        }

        fun close() { runCatching { ss.close() }; socks.forEach { runCatching { it.close() } }; socks.clear() }
    }
}

/**
 * Bound-service transport for a separate car-display APK, guarded by a signature permission
 * (only apps signed with Blindspot's key can bind). Messenger: what=1 register (replyTo gets
 * every message as a Bundle "json"), what=2 command (Bundle "json").
 */
class BoundCarService : Service() {
    private val messenger by lazy {
        Messenger(Handler(Looper.getMainLooper()) { m ->
            when (m.what) {
                1 -> m.replyTo?.let { clients += it }
                2 -> m.data?.getString("json")?.let { j ->
                    runCatching { (CarContract.decode(j) as? Message.Cmd)?.command?.let { CarDisplay.command(this, (application as App).graph, it) } }
                }
            }
            true
        })
    }

    override fun onBind(intent: Intent?): IBinder = messenger.binder

    companion object {
        private val clients = CopyOnWriteArrayList<Messenger>()
        fun broadcast(json: String) {
            clients.forEach { c ->
                runCatching { c.send(android.os.Message.obtain(null, 3).apply { data = android.os.Bundle().apply { putString("json", json) } }) }.onFailure { clients -= c }
            }
        }
    }
}


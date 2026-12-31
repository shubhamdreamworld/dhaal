package app.dhaal.browser

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.IBinder
import android.os.SystemClock
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import IPtProxy.Controller
import IPtProxy.IPtProxy as Pt
import IPtProxy.OnTransportEvents
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoPreferenceController
import org.mozilla.geckoview.WebExtension
import org.torproject.jni.TorService
import java.io.File

enum class VpnStatus { Off, Connecting, On, Error }

/** How Dhaal reaches the Tor network. Tried in this order until one works. */
enum class TorRoute(val label: String) {
    Direct("Direct"),
    Obfs4("Disguised (obfs4)"),
    Snowflake("Snowflake"),
}

data class TorCountry(val code: String, val name: String, val flag: String)

/** Exit countries ("" = let Tor pick the fastest). */
val TorCountries = listOf(
    TorCountry("", "Fastest", "⚡"),
    TorCountry("us", "United States", "🇺🇸"), TorCountry("ca", "Canada", "🇨🇦"),
    TorCountry("gb", "United Kingdom", "🇬🇧"), TorCountry("de", "Germany", "🇩🇪"),
    TorCountry("nl", "Netherlands", "🇳🇱"), TorCountry("fr", "France", "🇫🇷"),
    TorCountry("ch", "Switzerland", "🇨🇭"), TorCountry("se", "Sweden", "🇸🇪"),
    TorCountry("fi", "Finland", "🇫🇮"), TorCountry("ro", "Romania", "🇷🇴"),
    TorCountry("jp", "Japan", "🇯🇵"), TorCountry("sg", "Singapore", "🇸🇬"),
    TorCountry("in", "India", "🇮🇳"), TorCountry("au", "Australia", "🇦🇺"),
)

/**
 * Dhaal's one-tap VPN: the free Tor network, built in, nothing to set up.
 *
 * "Smart connect": tries a direct Tor connection first; if the network blocks Tor (common with
 * Indian ISPs, offices and schools) it switches by itself to disguised obfs4 bridges, then to
 * Snowflake (looks like a video call), and remembers what worked for next time.
 *
 * Only Dhaal's traffic goes through it: the "Dhaal core" extension routes every request and DNS
 * lookup to Tor's local SOCKS port. Until Tor is ready, requests are blocked rather than sent
 * directly (kill switch), and WebRTC is off. Dhaal has no servers and keeps no logs.
 */
class Vpn(private val context: Context, private val runtime: GeckoRuntime) {
    private val sp = context.getSharedPreferences("vpn", Context.MODE_PRIVATE)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    var enabled by mutableStateOf(sp.getString("mode", "Off") == "Tor")
        private set
    var status by mutableStateOf(VpnStatus.Off)
        private set
    var message by mutableStateOf("")
        private set
    var progress by mutableIntStateOf(0)
        private set
    var country by mutableStateOf(sp.getString("country", "")!!)
        private set
    /** The way in that is being tried / that worked. */
    var route by mutableStateOf(runCatching { TorRoute.valueOf(sp.getString("route", "Direct")!!) }.getOrDefault(TorRoute.Direct))
        private set

    var extension: WebExtension? = null
        private set
    private var port: WebExtension.Port? = null
    private var proxy = direct()
    private val waiting = mutableListOf<() -> Unit>()

    private var bound = false
    private var watchJob: Job? = null
    /** tor's own log: progress is read from it, so nothing waits on tor's control port. */
    private val torLog get() = File(context.getDir("TorService", Context.MODE_PRIVATE), "notices.log")

    val countryInfo: TorCountry get() = TorCountries.firstOrNull { it.code == country } ?: TorCountries[0]

    /** Pluggable transports (obfs4 / Snowflake), one controller per process. */
    private val pt: Controller by lazy {
        val dir = File(context.noBackupFilesDir, "pt").apply { mkdirs() }
        Controller(dir.absolutePath, false, false, "ERROR", object : OnTransportEvents {
            override fun connected(name: String?) { Log.i("Vpn", "$name ready") }
            override fun error(name: String?, error: Exception?) { Log.w("Vpn", "$name error: $error") }
            override fun stopped(name: String?, error: Exception?) { Log.i("Vpn", "$name stopped") }
        })
    }

    fun install() {
        runtime.webExtensionController
            .ensureBuiltIn("resource://android/assets/extensions/core/", CORE_ID)
            .accept({ ext ->
                if (ext == null) return@accept
                extension = ext
                ext.setMessageDelegate(object : WebExtension.MessageDelegate {
                    override fun onConnect(p: WebExtension.Port) {
                        port = p
                        CoreLink.connected(p)
                        p.setDelegate(object : WebExtension.PortDelegate {
                            // Answers to page reads and speed changes (CoreLink).
                            override fun onPortMessage(message: Any, p2: WebExtension.Port) { CoreLink.onMessage(message) }

                            override fun onDisconnect(p2: WebExtension.Port) {
                                if (port === p2) port = null
                                CoreLink.disconnected(p2)
                            }
                        })
                        sendProxy()
                    }
                }, "dhaal")
                waiting.forEach { it() }
                waiting.clear()
            }, { e -> Log.e("Vpn", "Dhaal core extension failed to install", e) })
        if (enabled) resume() else setProxy(direct())
    }

    /**
     * Dhaal (re)starts with the VPN on. Tor runs in its own process and outlives this one
     * ([DhaalTorService]); if it is still there and connected, Dhaal simply uses it again: no
     * new connection, no waiting. 0.2.2 always killed it and started over (found 26 Nov 2026: a
     * crash, then "the VPN has to connect again").
     */
    private fun resume() {
        setProxy(JSONObject().put("type", "block"))
        status = VpnStatus.Connecting
        message = "Connecting…"
        scope.launch {
            val ready = torProcessAlive() && withContext(Dispatchers.IO) {
                val done = runCatching { torLog.readLines().lastOrNull { "Bootstrapped" in it } }.getOrNull()?.contains("Bootstrapped 100%") == true
                done && runCatching { java.net.Socket().use { it.connect(java.net.InetSocketAddress("127.0.0.1", SOCKS_PORT), 1000) } }.isSuccess
            }
            if (!enabled) return@launch
            if (!ready) { connect(); return@launch }
            startTorService()
            bound = context.bindService(torIntent, connection, Context.BIND_AUTO_CREATE)
            setProxy(JSONObject().put("type", "socks").put("port", SOCKS_PORT))
            status = VpnStatus.On
            message = ""
            progress = 100
            Log.i("Vpn", "Tor was still connected: using it again")
        }
    }

    private fun torProcessAlive(): Boolean {
        val am = context.getSystemService(android.app.ActivityManager::class.java) ?: return false
        return am.runningAppProcesses?.any { it.processName == "${context.packageName}:tor" } == true
    }

    private val torIntent get() = Intent(context, DhaalTorService::class.java)

    /** Started, not only bound, so Tor keeps running when this process ends. */
    private fun startTorService() {
        runCatching { androidx.core.content.ContextCompat.startForegroundService(context, torIntent) }
            .onFailure { Log.w("Vpn", "Tor couldn't be started in the foreground; it runs while Dhaal is open", it) }
    }

    /** Runs [block] once the core extension is installed. */
    fun withExtension(block: (WebExtension) -> Unit) {
        extension?.let(block) ?: waiting.add { block(extension!!) }
    }

    // ---- the one button ------------------------------------------------------------------

    fun toggle() = if (enabled) disconnect() else connect()

    fun connect() {
        enabled = true
        save()
        setProxy(JSONObject().put("type", "block"))
        status = VpnStatus.Connecting
        message = "Connecting…"
        progress = 0
        // The route that worked is remembered per kind of network (25 Oct 2026: a phone that
        // once needed Snowflake on campus Wi-Fi kept using that slowest route on mobile data,
        // where a direct connection is many times faster). A different network starts again
        // from Direct, the fastest; Smart connect falls back from there as before.
        startTor(if (sp.getString("routeNet", null) == networkKind()) route else TorRoute.Direct)
    }

    /**
     * Which network carries the phone's traffic now: its kind, and for Wi-Fi and Ethernet which
     * one, told apart by its router and DNS addresses (no location permission needed, unlike the
     * Wi-Fi name). Speed (owner, 29 Oct 2026: "speed over VPN reduced too much"): with only
     * "wifi", a bridge that one blocked Wi-Fi (campus, office) once needed was then used on every
     * Wi-Fi, home included, where a direct connection is many times faster. Only a hash is kept.
     */
    private fun networkKind(): String {
        val cm = context.getSystemService(android.net.ConnectivityManager::class.java) ?: return "other"
        val net = cm.activeNetwork
        val caps = cm.getNetworkCapabilities(net) ?: return "other"
        val kind = when {
            caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI) -> "wifi"
            caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_CELLULAR) -> return "cellular"
            caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_ETHERNET) -> "ethernet"
            else -> return "other"
        }
        val lp = runCatching { cm.getLinkProperties(net) }.getOrNull() ?: return kind
        val gateways = lp.routes.filter { it.isDefaultRoute }.mapNotNull { it.gateway?.hostAddress }.sorted()
        val dns = lp.dnsServers.mapNotNull { it.hostAddress }.sorted()
        return kind + ":" + (gateways + dns + listOfNotNull(lp.domains)).joinToString(",").hashCode().toUInt().toString(16)
    }

    fun disconnect() {
        enabled = false
        save()
        watchJob?.cancel()
        stopTor()
        setProxy(direct())
        status = VpnStatus.Off
        message = ""
        progress = 0
    }

    /** Changing the exit country restarts tor with the new choice (a few seconds once cached). */
    fun setTorCountry(code: String) {
        country = code
        save()
        if (enabled) connect()
    }

    /** New identity: a fresh tor, so sites see a different address from now on. */
    fun newCircuit(): Boolean {
        if (!enabled) return false
        connect()
        return true
    }

    // ---- Tor -----------------------------------------------------------------------------

    // Tor runs in Dhaal's ":tor" process, started as [DhaalTorService]; the binding tells us when
    // that process ends.
    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, binder: IBinder) {}

        // The ":tor" process ended while the VPN is on (Android needed the memory): connect again,
        // with pages blocked meanwhile, as when switching it on.
        override fun onServiceDisconnected(name: ComponentName) {
            if (!enabled || !bound) return
            Log.w("Vpn", "Tor stopped unexpectedly; reconnecting")
            connect()
        }
    }

    private fun startTor(r: TorRoute) {
        route = r
        progress = 0
        watchJob?.cancel()
        scope.launch {
            // tor can only start once per process, so every (re)start gets a fresh ":tor" process.
            stopTor(keepTransports = false)
            delay(400)
            val lines = withContext(Dispatchers.IO) { routeConfig(r) }
            withContext(Dispatchers.IO) {
                torLog.delete()
                TorService.getTorrc(context).writeText(
                    (lines + speedLines() + exitLines() + "Log notice file ${torLog.absolutePath}").joinToString("\n", postfix = "\n"),
                )
            }
            if (!enabled) return@launch
            startTorService()
            bound = context.bindService(torIntent, connection, Context.BIND_AUTO_CREATE)
            if (!bound) { status = VpnStatus.Error; message = "Couldn't start Tor"; return@launch }
            watch()
        }
    }

    /**
     * Speed (owner, 26 Oct 2026: "tune Tor only"). Same three hops and the same privacy, less
     * waiting:
     * - Conflux: a stream may run over two circuits at once and move to the faster one
     *   (Tor 0.4.8+; explicit, in case a consensus parameter leaves it off).
     * - More circuits built ahead, so a new site rarely waits for one.
     * - A circuit that works is kept 15 minutes instead of 10, so fewer pages stall while a new
     *   one is built (sites are still separated from each other by their own connections).
     * - IPv6 to relays where the network has it (often less congested on mobile networks).
     * - A keepalive so a link the network drops quietly is noticed in 1 minute, not 5.
     */
    private fun speedLines(): List<String> = listOf(
        "ConfluxEnabled 1",
        "MaxClientCircuitsPending 48",
        "MaxCircuitDirtiness 900",
        "ClientUseIPv6 1",
        "ClientPreferIPv6ORPort auto",
        "KeepalivePeriod 60",
    )

    /** torrc lines for a route; starts the matching pluggable transport. */
    private fun routeConfig(r: TorRoute): List<String> {
        val bridges = runCatching { JSONObject(context.assets.open("tor/builtin-bridges.json").bufferedReader().readText()) }.getOrNull()
        fun lines(key: String) = bridges?.optJSONArray(key)?.let { a -> List(a.length()) { "Bridge " + a.getString(it) } }.orEmpty()
        return when (r) {
            TorRoute.Direct -> listOf("UseBridges 0")
            TorRoute.Obfs4 -> {
                runCatching { pt.start(Pt.Obfs4, null) }.onFailure { Log.w("Vpn", "obfs4", it) }
                listOf("UseBridges 1", "ClientTransportPlugin obfs4 socks5 127.0.0.1:${pt.port(Pt.Obfs4)}") + lines("obfs4")
            }
            TorRoute.Snowflake -> {
                val first = bridges?.optJSONArray("snowflake")?.optString(0).orEmpty()
                fun arg(name: String) = Regex("(?:^| )$name=(\\S+)").find(first)?.groupValues?.get(1).orEmpty()
                pt.snowflakeIceServers = arg("ice")
                pt.snowflakeBrokerUrl = arg("url")
                pt.snowflakeFrontDomains = arg("fronts")
                pt.snowflakeAmpCacheUrl = ""
                pt.snowflakeSqsUrl = ""
                pt.snowflakeSqsCreds = ""
                runCatching { pt.start(Pt.Snowflake, null) }.onFailure { Log.w("Vpn", "snowflake", it) }
                listOf("UseBridges 1", "ClientTransportPlugin snowflake socks5 127.0.0.1:${pt.port(Pt.Snowflake)}") + lines("snowflake")
            }
        }
    }

    /**
     * Exit country. tor needs a GeoIP database to know which relays are in which country
     * (tor-android ships none), so Dhaal bundles Tor's own and unpacks it once.
     */
    private fun exitLines(): List<String> {
        if (country.isEmpty()) return emptyList()
        val geo = File(context.noBackupFilesDir, "geoip")
        val version = context.packageManager.getPackageInfo(context.packageName, 0).lastUpdateTime
        if (!geo.exists() || sp.getLong("geoipFrom", 0) != version) runCatching {
            val tmp = File(geo.path + ".tmp")
            context.assets.open("tor/geoip").use { i -> tmp.outputStream().use { i.copyTo(it) } }
            tmp.renameTo(geo)
            sp.edit { putLong("geoipFrom", version) }
        }
        return listOf("GeoIPFile ${geo.absolutePath}", "ExitNodes {$country}", "StrictNodes 1")
    }

    /**
     * Follows tor's progress ("Bootstrapped 45% …" in its log) once a second. If it hasn't moved
     * for a while, the network is probably blocking this route, so the next one is tried.
     */
    private fun watch() {
        watchJob?.cancel()
        watchJob = scope.launch {
            var lastMove = SystemClock.elapsedRealtime()
            var last = -1
            while (enabled) {
                val line = withContext(Dispatchers.IO) {
                    runCatching { torLog.readLines().lastOrNull { "Bootstrapped" in it } }.getOrNull()
                }
                val p = line?.let { Regex("""Bootstrapped (\d+)%""").find(it)?.groupValues?.get(1)?.toIntOrNull() } ?: 0
                if (p != last) { last = p; lastMove = SystemClock.elapsedRealtime(); Log.i("Vpn", "tor ${route.name}: ${line.orEmpty()}") }
                progress = p
                if (p >= 100) {
                    setProxy(JSONObject().put("type", "socks").put("port", SOCKS_PORT))
                    status = VpnStatus.On
                    message = ""
                    save() // remember the route that worked, and on which kind of network
                    sp.edit { putString("routeNet", networkKind()) }
                    Log.i("Vpn", "connected via ${route.name} on ${networkKind()}")
                    return@launch
                }
                message = "Connecting… $p%" + if (route != TorRoute.Direct) " · ${route.label}" else ""
                // Snowflake is slower to get going, so it gets more patience.
                val patience = if (route == TorRoute.Snowflake) 90_000 else 30_000
                if (SystemClock.elapsedRealtime() - lastMove > patience) {
                    val next = TorRoute.entries.getOrNull(route.ordinal + 1) ?: TorRoute.Direct
                    Log.i("Vpn", "stalled at $p% via ${route.name}; trying ${next.name}")
                    message = "This network blocks ${route.label.lowercase()} Tor. Trying ${next.label}…"
                    startTor(next)
                    return@launch
                }
                delay(1000)
            }
        }
    }

    /** Stops tor by ending Dhaal's ":tor" process (same app, so this is allowed). */
    private fun stopTor(keepTransports: Boolean = false) {
        if (bound) runCatching { context.unbindService(connection) }
        bound = false
        // No longer "started", so Android doesn't bring it back after the process is ended.
        runCatching { context.stopService(torIntent) }
        val am = context.getSystemService(android.app.ActivityManager::class.java)
        am?.runningAppProcesses?.filter { it.processName == "${context.packageName}:tor" }?.forEach { android.os.Process.killProcess(it.pid) }
        if (!keepTransports) {
            runCatching { pt.stop(Pt.Obfs4) }
            runCatching { pt.stop(Pt.Snowflake) }
        }
    }

    // ---- plumbing ------------------------------------------------------------------------

    private fun direct() = JSONObject().put("type", "direct")

    private fun setProxy(p: JSONObject) {
        proxy = p
        sendProxy()
        lockEngine(p.optString("type"))
    }

    /**
     * The same route in the engine's own settings. The core extension normally decides, but it lives
     * in a process of its own that Android may close when memory runs out: pages must then still go
     * through Tor (or nowhere), never straight out.
     */
    private fun lockEngine(type: String) {
        val user = GeckoPreferenceController.PREF_BRANCH_USER
        fun failed(e: Throwable?) { Log.e("Vpn", "engine route not set: $e") }
        if (type == "direct") {
            GeckoPreferenceController.setGeckoPref("network.proxy.type", 0, user).accept({}, ::failed)
            return
        }
        GeckoPreferenceController.setGeckoPref("network.proxy.socks", "127.0.0.1", user).accept({}, ::failed)
        // Port 9 is closed: nothing leaves until Tor is connected.
        GeckoPreferenceController.setGeckoPref("network.proxy.socks_port", if (type == "socks") SOCKS_PORT else 9, user).accept({}, ::failed)
        GeckoPreferenceController.setGeckoPref("network.proxy.socks_remote_dns", true, user).accept({}, ::failed)
        GeckoPreferenceController.setGeckoPref("network.proxy.type", 1, user).accept({}, ::failed)
    }

    private fun sendProxy() {
        runCatching { port?.postMessage(JSONObject().put("type", "proxy").put("proxy", proxy)) }
    }

    private fun save() = sp.edit {
        putString("mode", if (enabled) "Tor" else "Off")
        putString("country", country)
        putString("route", route.name)
    }

    companion object {
        const val CORE_ID = "core@dhaal.app"
        /** SOCKSPort from tor-android's torrc-defaults. */
        const val SOCKS_PORT = 9050
    }
}

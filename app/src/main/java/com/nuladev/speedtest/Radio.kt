package com.nuladev.speedtest

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.LocationManager
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.NetworkCapabilities
import android.net.wifi.ScanResult
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.telephony.CellInfoLte
import android.telephony.CellInfoNr
import android.telephony.SignalStrength
import android.telephony.SubscriptionManager
import android.telephony.TelephonyCallback
import android.telephony.TelephonyDisplayInfo
import android.telephony.TelephonyManager
import androidx.annotation.RequiresApi
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.net.Inet4Address
import java.util.Calendar
import kotlin.concurrent.thread
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** What the phone is connected to: Wi-Fi band and signal, or LTE / 5G. Main thread only. */
@SuppressLint("MissingPermission")
object Radio {
    private lateinit var app: Context
    private lateinit var wifi: WifiManager
    private lateinit var cm: ConnectivityManager
    private val main = Handler(Looper.getMainLooper())
    private var lastScan = 0L

    var freq by mutableIntStateOf(0); private set
    var rssi by mutableIntStateOf(-127); private set
    var linkSpeed by mutableIntStateOf(0); private set
    var standard by mutableIntStateOf(0); private set
    var name by mutableStateOf(""); private set
    var nets by mutableStateOf<List<WifiNet>>(emptyList()); private set
    var allowed by mutableStateOf(false); private set
    var locationOn by mutableStateOf(true); private set

    var mobile by mutableStateOf(""); private set
    /** 1 = 5G alone, 2 = 5G with LTE, 3 = LTE on several bands, 4 = plain LTE */
    private var mobileKind by mutableIntStateOf(0)
    val mobileMore get() = when (mobileKind) {
        1 -> tr("5G on its own (SA)", "Samostalni 5G (SA)")
        2 -> tr("5G together with LTE (NSA)", "5G zajedno sa LTE (NSA)")
        3 -> tr("4G LTE on several bands", "4G LTE na više opsega")
        4 -> "4G LTE"
        else -> ""
    }
    var carrier by mutableStateOf(""); private set
    var mobileDbm by mutableIntStateOf(0); private set
    /** Android's own judgement of the mobile signal, 0-4 like the bars at the top; -1 = not known yet */
    var mobileBars by mutableIntStateOf(-1); private set
    /** The name from the phone's settings, or its model */
    var phoneName by mutableStateOf(""); private set
    var mobileBand by mutableStateOf(""); private set

    fun start(c: Context) {
        app = c
        wifi = c.getSystemService(WifiManager::class.java)
        cm = c.getSystemService(ConnectivityManager::class.java)
        if (Build.VERSION.SDK_INT >= 31) runCatching { listenMobile() }
        readName()
        poll()
    }

    /** "5 GHz" on Wi-Fi, "LTE" or "5G" on mobile data, empty when not known. */
    fun link(n: Net) = when {
        n == Net.WIFI && freq > 0 -> bandName(bandOf(freq))
        n == Net.MOBILE -> mobile
        else -> ""
    }

    // ---- Wi-Fi

    /** Everything one look at the phone tells */
    private class Now(
        val allowed: Boolean, val locationOn: Boolean, val freq: Int, val rssi: Int, val linkSpeed: Int, val standard: Int, val name: String,
        /** Null = not on mobile data, the last one stays */
        val band: String?, val carrier: String?,
    )

    /** Asks Android, which can take some milliseconds; changes nothing here, so any thread can do it. */
    @Suppress("DEPRECATION")
    private fun read(): Now {
        val allowed = app.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val locationOn = app.getSystemService(LocationManager::class.java)?.isLocationEnabled ?: false
        val i = runCatching { wifi.connectionInfo }.getOrNull()?.takeIf { it.frequency > 0 && it.rssi > -127 }
        return Now(
            allowed, locationOn, i?.frequency ?: 0, i?.rssi ?: -127, i?.linkSpeed ?: 0,
            if (i != null && Build.VERSION.SDK_INT >= 30) i.wifiStandard else 0,
            i?.ssid.orEmpty().removeSurrounding("\"").takeIf { it != "<unknown ssid>" }.orEmpty(),
            if (App.net == Net.MOBILE) readBand(allowed && locationOn) else null,
            // Some phones report the operator late or not at all; then the SIM card's own name helps
            runCatching { phone()?.let { p -> p.networkOperatorName.orEmpty().ifBlank { p.simOperatorName.orEmpty() } } }.getOrNull()?.takeIf { it.isNotBlank() },
        )
    }

    private fun show(n: Now) {
        allowed = n.allowed; locationOn = n.locationOn
        freq = n.freq; rssi = n.rssi; linkSpeed = n.linkSpeed; standard = n.standard; name = n.name
        n.band?.let { mobileBand = it }
        n.carrier?.let { carrier = it }
    }

    /** Reads the current state right now, for when the next line needs it. */
    fun poll() = show(read())

    /** The same for screens that ask every second or two: the reading is off the main thread, so animations don't stutter. */
    suspend fun look() = show(withContext(Dispatchers.IO) { read() })

    /** Once each time the app is opened; it hardly ever changes. */
    fun readName() {
        phoneName = runCatching { android.provider.Settings.Global.getString(app.contentResolver, "device_name") }.getOrNull()?.trim()?.ifEmpty { null } ?: android.os.Build.MODEL.orEmpty()
    }

    /** "Wi-Fi 6" and so on */
    fun wifiName(standard: Int) = when (standard) { 4 -> "Wi-Fi 4"; 5 -> "Wi-Fi 5"; 6 -> "Wi-Fi 6"; 8 -> "Wi-Fi 7"; else -> "" }
    val standardName get() = wifiName(standard)

    /** Reads the last scan and starts a new one every 31 s (Android allows 4 in 2 minutes). */
    suspend fun scan() {
        if (!allowed || !locationOn) { nets = emptyList(); return }
        val now = SystemClock.elapsedRealtime()
        val again = lastScan == 0L || now - lastScan > 31_000
        if (again) lastScan = now
        val own = name
        nets = withContext(Dispatchers.IO) { found(again, own) }
    }

    @Suppress("DEPRECATION")
    private fun found(again: Boolean, own: String): List<WifiNet> {
        if (again) runCatching { wifi.startScan() }
        val hereId = runCatching { wifi.connectionInfo?.bssid }.getOrNull()
        return runCatching { wifi.scanResults }.getOrNull().orEmpty().filter { it.BSSID != null && it.frequency in 2400..7200 }.map { r ->
            val ssid = r.SSID.orEmpty()
            val width = when (r.channelWidth) {
                ScanResult.CHANNEL_WIDTH_40MHZ -> 40
                ScanResult.CHANNEL_WIDTH_80MHZ, ScanResult.CHANNEL_WIDTH_80MHZ_PLUS_MHZ -> 80
                ScanResult.CHANNEL_WIDTH_160MHZ -> 160
                5 -> 320
                else -> 20
            }
            WifiNet(
                ssid, r.BSSID, r.level, r.frequency, if (width > 20 && r.centerFreq0 > 0) r.centerFreq0 else r.frequency, width,
                security(r.capabilities.orEmpty()), r.BSSID == hereId || (own.isNotEmpty() && baseName(ssid) == baseName(own)),
                if (Build.VERSION.SDK_INT >= 30) r.wifiStandard else 0, r.BSSID == hereId,
            )
        }.sortedWith(compareByDescending<WifiNet> { it.here }.thenByDescending { it.level })
    }

    private fun security(c: String): String {
        val three = "SAE" in c
        val two = "RSN" in c || "WPA2" in c
        return when {
            three && "PSK" in c -> "WPA2/WPA3"
            three -> "WPA3"
            "OWE" in c -> "OWE"
            two -> "WPA2"
            "WPA" in c -> "WPA"
            "WEP" in c -> "WEP"
            else -> ""
        }
    }

    /** This phone's and the router's address on the Wi-Fi. */
    @Suppress("DEPRECATION")
    fun lan(): Pair<String?, String?> {
        val p: LinkProperties? = cm.allNetworks.firstOrNull { n ->
            cm.getNetworkCapabilities(n)?.let { it.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) && !it.hasTransport(NetworkCapabilities.TRANSPORT_VPN) } == true
        }?.let { cm.getLinkProperties(it) }
        val me = p?.linkAddresses?.map { it.address }?.firstOrNull { it is Inet4Address }?.hostAddress
        val router = p?.routes?.firstOrNull { it.isDefaultRoute && it.gateway is Inet4Address }?.gateway?.hostAddress
        return me to router
    }

    // ---- mobile

    private fun phone(): TelephonyManager? {
        val t = app.getSystemService(TelephonyManager::class.java) ?: return null
        val id = SubscriptionManager.getDefaultDataSubscriptionId()
        return if (id == SubscriptionManager.INVALID_SUBSCRIPTION_ID) t else t.createForSubscriptionId(id)
    }

    @RequiresApi(31)
    private class Listener : TelephonyCallback(), TelephonyCallback.DisplayInfoListener, TelephonyCallback.SignalStrengthsListener {
        override fun onDisplayInfoChanged(info: TelephonyDisplayInfo) = show(info.networkType, info.overrideNetworkType)
        override fun onSignalStrengthsChanged(s: SignalStrength) {
            mobileBars = s.level
            mobileDbm = s.cellSignalStrengths.firstOrNull()?.dbm?.takeIf { it in -150..-20 } ?: 0
        }
    }
    /** Kept here because Android itself only holds on to listeners weakly */
    private var listener: Any? = null

    @RequiresApi(31)
    private fun listenMobile() {
        val l = Listener()
        listener = l
        phone()?.registerTelephonyCallback({ main.post(it) }, l)
    }

    private fun show(type: Int, extra: Int) {
        phone()?.networkOperatorName?.takeIf { it.isNotBlank() }?.let { carrier = it }
        val (name, kind) = when {
            type == TelephonyManager.NETWORK_TYPE_NR -> "5G" to 1
            // The phone reports "LTE" here, but it uses 5G at the same time
            extra == 5 -> "5G+" to 2
            extra == 3 || extra == 4 -> "5G" to 2
            type == TelephonyManager.NETWORK_TYPE_LTE && (extra == 1 || extra == 2) -> "LTE+" to 3
            type == TelephonyManager.NETWORK_TYPE_LTE -> "LTE" to 4
            type in listOf(3, 5, 6, 8, 9, 10, 12, 14, 15, 17) -> "3G" to 0
            type in listOf(1, 2, 4, 7, 11, 16) -> "2G" to 0
            else -> "" to 0
        }
        mobile = name
        mobileKind = kind
    }

    /** "B3" or "n78"; Android gives this only with the location permission. */
    private fun readBand(may: Boolean): String {
        return if (!may || Build.VERSION.SDK_INT < 30) "" else runCatching {
            phone()?.allCellInfo.orEmpty().filter { it.isRegistered }.flatMap { c ->
                when (c) {
                    is CellInfoLte -> c.cellIdentity.bands.map { "B$it" }
                    is CellInfoNr -> (c.cellIdentity as? android.telephony.CellIdentityNr)?.bands?.map { "n$it" }.orEmpty()
                    else -> emptyList()
                }
            }.distinct().take(4).joinToString(", ")
        }.getOrDefault("")
    }
}

/** Usual Wi-Fi speed for each 3 hours of the day, once there are 10 Wi-Fi tests at 3 different times. */
fun dayPattern(l: List<Result> = App.history.filter { it.net == Net.WIFI }): List<Double>? {
    if (l.size < 10) return null
    val c = Calendar.getInstance()
    return byTime(l.map { r -> c.timeInMillis = r.time; c.get(Calendar.HOUR_OF_DAY) to r.down }).takeIf { p -> p.count { it > 0 } >= 3 }
}

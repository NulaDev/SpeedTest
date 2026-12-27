package com.nuladev.speedtest

import java.io.BufferedInputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URI
import java.net.URL
import java.net.UnknownHostException
import java.util.Base64
import java.util.Random
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory
import kotlin.concurrent.thread
import kotlin.math.abs

/**
 * Speed test against M-Lab with their ndt7 protocol (no Android classes here, so it can be tested on a PC).
 * Protocol: https://github.com/m-lab/ndt-server/blob/main/spec/ndt7-protocol.md
 * M-Lab allows 40 tests a day; after that it answers 204.
 */
class Engine(
    private val locateUrl: String = "https://locate.measurementlab.net/v2/nearest/ndt/ndt7?client_name=nuladev-speedtest",
    private val tls: SSLSocketFactory = SSLSocketFactory.getDefault() as SSLSocketFactory,
    /** Null = the closest M-Lab server */
    private val other: LibreServer? = null,
) {
    enum class Phase { PING, DOWN, UP }
    enum class Why { OFFLINE, LIMIT, SERVER }
    class Failed(val why: Why, cause: Throwable? = null) : Exception(why.name, cause)
    class Stopped : Exception()

    /** Speeds in Mbps, times in ms. [busyPing] is 0 when the server didn't report it. */
    data class Outcome(
        val down: Double, val up: Double, val ping: Double, val jitter: Double,
        val busyPing: Double, val bytes: Long, val city: String,
    )

    private data class Server(val down: String, val up: String, val city: String)
    /** What really arrived during the upload, reported by the server */
    private class Got { @Volatile var mbps = 0.0; @Volatile var ended = false; @Volatile var settled = false; @Volatile var finished = false }
    private class Part(val mbps: Double, val bytes: Long, val rtts: List<Double>)

    @Volatile private var stopped = false
    @Volatile private var socket: Socket? = null
    private val libre = other?.let { Libre(it, tls) { stopped } }

    fun stop() {
        stopped = true
        // Closing can block on some phones, so never on the caller's (UI) thread
        thread { runCatching { socket?.close() }; libre?.close() }
    }

    /**
     * Runs the test on the calling thread. Throws [Failed] or [Stopped].
     * [onLive] gets the average speed so far and the speed right now.
     * [most] = about how many bytes it may use, 0 = no limit.
     * [quick] = only a 6-second download (Quick and automatic tests); upload is then 0.
     */
    private var mostDown = Long.MAX_VALUE
    private var mostUp = Long.MAX_VALUE
    fun run(quick: Boolean = false, most: Long = 0, onLive: (Phase, Double, Double) -> Unit): Outcome {
        if (most > 0) { mostDown = if (quick) most else most * 3 / 4; mostUp = most / 4 }
        try {
            if (other != null && libre != null) return measureOther(other, libre, quick, onLive)
            var last: Exception? = null
            for (s in locate().take(3)) {
                check()
                try {
                    return measure(s, quick, onLive)
                } catch (e: IOException) {
                    check()
                    last = e
                }
            }
            throw Failed(Why.SERVER, last)
        } catch (e: Failed) {
            check()
            throw e
        }
    }

    private fun check() { if (stopped) throw Stopped() }

    private fun measure(s: Server, quick: Boolean, onLive: (Phase, Double, Double) -> Unit): Outcome {
        onLive(Phase.PING, 0.0, 0.0)
        val pings = pings(URI(s.down)) { onLive(Phase.PING, it, it) }
        val ping = median(pings)
        val jitter = pings.zipWithNext { a, b -> abs(a - b) }.average()
        onLive(Phase.DOWN, 0.0, 0.0)
        val d = download(s.down, if (quick) 6 else 12) { avg, now -> onLive(Phase.DOWN, avg, now) }
        check()
        if (!quick) onLive(Phase.UP, 0.0, 0.0)
        val u = if (quick) Part(0.0, 0, emptyList()) else upload(s.up) { avg, now -> onLive(Phase.UP, avg, now) }
        check()
        return Outcome(d.mbps, u.mbps, ping, jitter, if (d.rtts.isEmpty()) 0.0 else maxOf(ping, median(d.rtts)), d.bytes + u.bytes, s.city)
    }

    private fun measureOther(s: LibreServer, libre: Libre, quick: Boolean, onLive: (Phase, Double, Double) -> Unit): Outcome = try {
        onLive(Phase.PING, 0.0, 0.0)
        val u = URI(s.down)
        val pings = pings(u) { onLive(Phase.PING, it, it) }
        val ping = median(pings)
        val address = InetSocketAddress(u.host, if (u.port > 0) u.port else if (u.scheme == "http") 80 else 443)
        onLive(Phase.DOWN, 0.0, 0.0)
        val d = libre.download(if (quick) 6 else 10, mostDown, address) { avg, now -> onLive(Phase.DOWN, avg, now) }
        check()
        if (!quick) onLive(Phase.UP, 0.0, 0.0)
        val up = if (quick) null else libre.upload(10, mostUp) { avg, now -> onLive(Phase.UP, avg, now) }
        check()
        Outcome(d.mbps, up?.mbps ?: 0.0, ping, pings.zipWithNext { a, b -> abs(a - b) }.average(), if (d.pings.isEmpty()) 0.0 else maxOf(ping, median(d.pings)), d.bytes + (up?.bytes ?: 0), s.id)
    } catch (e: IOException) {
        check()
        throw Failed(Why.SERVER, e)
    }

    // ---- finding a server

    private fun locate(): List<Server> {
        val c = URL(locateUrl).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 8000
            c.readTimeout = 8000
            c.setRequestProperty("User-Agent", AGENT)
            c.setRequestProperty("Accept", "application/json")
            val code = c.responseCode
            if (code == 204 || code == 429) throw Failed(Why.LIMIT)
            if (code != 200) throw Failed(Why.SERVER)
            val list = parseServers(c.inputStream.bufferedReader().readText())
            return list.ifEmpty { throw Failed(Why.SERVER) }
        } catch (e: UnknownHostException) {
            throw Failed(Why.OFFLINE, e)
        } catch (e: IOException) {
            throw Failed(Why.SERVER, e)
        } finally {
            c.disconnect()
        }
    }

    private fun parseServers(json: String): List<Server> = json.split("\"machine\"").drop(1).mapNotNull { part ->
        fun text(key: String) = Regex("\"" + Regex.escape(key) + "\"\\s*:\\s*\"([^\"]*)\"").find(part)?.groupValues?.get(1)
            ?.replace("\\u0026", "&")?.replace("\\/", "/")
        val down = text("wss:///ndt/v7/download") ?: return@mapNotNull null
        val up = text("wss:///ndt/v7/upload") ?: return@mapNotNull null
        Server(down, up, text("city").orEmpty())
    }

    // ---- ping: how long it takes to open a connection to the server

    private fun pings(u: URI, on: (Double) -> Unit): List<Double> {
        val port = if (u.port > 0) u.port else if (u.scheme == "http") 80 else 443
        val address = connect(u.host, port).use { it.inetAddress }
        val out = ArrayList<Double>()
        repeat(8) {
            check()
            Socket().use { s ->
                val t = System.nanoTime()
                s.connect(InetSocketAddress(address, port), 4000)
                out += (System.nanoTime() - t) / 1e6
            }
            on(median(out))
            Thread.sleep(90)
        }
        return out
    }

    private fun connect(host: String, port: Int): Socket {
        var last: IOException? = null
        // IPv6 and IPv4: use the first address that answers
        for (a in InetAddress.getAllByName(host)) {
            check()
            val s = Socket()
            try {
                s.connect(InetSocketAddress(a, port), 5000)
                return s
            } catch (e: IOException) {
                s.close()
                last = e
            }
        }
        throw last ?: IOException("no address")
    }

    // ---- download and upload

    private fun download(url: String, seconds: Int, on: (Double, Double) -> Unit): Part = Ws(url).use { ws ->
        val start = System.nanoTime()
        val rtts = ArrayList<Double>()
        var seen = 0L
        var end = start
        var shown = 0L
        val settled = Settled(1.5, 0.0, minOf(seconds, 10).toDouble(), mostDown)
        var early: Double? = null
        // The last half second, for the speed right now
        val recent = ArrayDeque<Pair<Long, Long>>().apply { add(start to 0L) }
        // The server stops after 10 s. A stuck connection is cut soon after that, so the screen doesn't stand still
        guard(ws, minOf(seconds * 1000L + 500, 11_000L)) {
            ws.read(onText = { m -> RTT.find(m)?.let { if (System.nanoTime() - start > 1_500_000_000L) rtts += it.groupValues[1].toDouble() / 1000 } }) { n ->
                seen += n
                end = System.nanoTime()
                if (end - shown > 80_000_000L) {
                    shown = end
                    recent.addLast(end to seen)
                    while (recent.size > 2 && end - recent.first().first > 500_000_000L) recent.removeFirst()
                    if (end - start > 300_000_000L) on(mbps(seen, end - start), recent.first().let { (t, b) -> mbps(seen - b, end - t) })
                    early = settled.add((end - start) / 1e9, seen)
                }
                early == null && !stopped && end - start < seconds * 1_000_000_000L
            }
        }
        check()
        // The server ends the test after about 10 s; much less than that means the connection broke
        if (early == null && end - start < 3_000_000_000L) throw IOException("download ended early")
        Part(early ?: mbps(seen, end - start), seen, rtts)
    }

    /**
     * Sends for 10 s, or until the speed has settled. The writing happens on its own thread: on a slow line one write can take seconds,
     * and the result must not wait for it, nor for the goodbye with the server.
     */
    private fun upload(url: String, on: (Double, Double) -> Unit): Part {
        val ws = Ws(url)
        val got = Got()
        val sent = java.util.concurrent.atomic.AtomicLong()
        val start = System.nanoTime()
        val reader = thread(name = "upload-reader", isDaemon = true) {
            var lastB = 0L
            var lastT = 0L
            val settled = Settled(2.0, 0.0, 10.0, mostUp)
            runCatching {
                ws.read(onText = { m ->
                    val tcp = m.substringAfter("\"TCPInfo\"", "")
                    val b = RECEIVED.find(tcp)?.groupValues?.get(1)?.toLong()
                    val t = ELAPSED.find(tcp)?.groupValues?.get(1)?.toLong()
                    if (b != null && t != null && t > 300_000 && !got.finished) {
                        got.mbps = b * 8.0 / t
                        // Server times are in microseconds
                        on(got.mbps, if (t > lastT) (b - lastB) * 8.0 / (t - lastT) else got.mbps)
                        lastB = b
                        lastT = t
                        settled.add(t / 1e6, b)?.let { got.finished = true; got.mbps = it; got.settled = true }
                    }
                }) { true }
            }
            got.ended = true
        }
        thread(name = "upload-writer", isDaemon = true) {
            val data = ByteArray(1 shl 20).also { Random().nextBytes(it) }
            var size = 1 shl 13
            runCatching {
                while (!got.finished && !got.ended) {
                    ws.sendBinary(data, size)
                    val all = sent.addAndGet(size.toLong())
                    if (size < data.size && size < all / 16) size *= 2
                }
            }.onFailure { got.ended = true }
        }
        try {
            while (System.nanoTime() - start < 10_000_000_000L && !got.ended && !got.settled) {
                check()
                Thread.sleep(80)
                val t = System.nanoTime() - start
                if (got.mbps == 0.0 && t > 1_000_000_000L) mbps(sent.get(), t).let { on(it, it) }
            }
        } finally {
            got.finished = true
            thread(name = "goodbye", isDaemon = true) {
                val cut = thread(isDaemon = true) { try { Thread.sleep(1500); ws.close() } catch (_: InterruptedException) {} }
                runCatching { ws.sendClose(); reader.join(1000) }
                cut.interrupt()
                ws.close()
            }
        }
        check()
        val took = System.nanoTime() - start
        if (!got.settled && took < 3_000_000_000L) throw IOException("upload ended early")
        return Part(if (got.mbps > 0) got.mbps else mbps(sent.get(), took), sent.get(), emptyList())
    }

    /** Cuts the connection if a slow network keeps [block] stuck. A cut after the test time is normal. */
    private fun guard(ws: Ws, ms: Long, block: () -> Unit) {
        val t = thread(name = "guard", isDaemon = true) {
            try { Thread.sleep(ms); ws.close() } catch (_: InterruptedException) {}
        }
        try {
            block()
        } catch (_: IOException) {
            // Dropped connections are common at the end of a test; the caller checks how long it ran
        } finally {
            t.interrupt()
        }
    }

    /** A small WebSocket client: just what ndt7 needs. */
    private inner class Ws(url: String) : AutoCloseable {
        private val s: Socket
        private val raw: Socket
        private val input: InputStream
        private val out: java.io.OutputStream
        private val rnd = Random()

        init {
            val u = URI(url)
            val secure = u.scheme != "ws"
            val port = if (u.port > 0) u.port else if (secure) 443 else 80
            raw = connect(u.host, port)
            socket = raw
            try {
                raw.tcpNoDelay = true
                raw.soTimeout = 7000
                s = if (secure) (tls.createSocket(raw, u.host, port, true) as SSLSocket).apply {
                    sslParameters = sslParameters.apply { endpointIdentificationAlgorithm = "HTTPS" }
                    startHandshake()
                } else raw
                input = BufferedInputStream(s.getInputStream(), 1 shl 16)
                out = s.getOutputStream()
                val key = Base64.getEncoder().encodeToString(ByteArray(16).also { rnd.nextBytes(it) })
                val path = u.rawPath + (u.rawQuery?.let { "?$it" } ?: "")
                out.write(
                    ("GET $path HTTP/1.1\r\nHost: ${u.host}${if (u.port > 0) ":${u.port}" else ""}\r\nUpgrade: websocket\r\nConnection: Upgrade\r\n" +
                        "Sec-WebSocket-Key: $key\r\nSec-WebSocket-Version: 13\r\nSec-WebSocket-Protocol: net.measurementlab.ndt.v7\r\nUser-Agent: $AGENT\r\n\r\n").toByteArray(),
                )
                out.flush()
                val head = StringBuilder()
                while (!head.endsWith("\r\n\r\n")) {
                    head.append(byte().toChar())
                    if (head.length > 16_384) throw IOException("bad answer")
                }
                if (head.split(' ').getOrNull(1) != "101") throw IOException("server said: " + head.lineSequence().first())
            } catch (e: Throwable) {
                raw.close()
                throw e
            }
        }

        private fun byte(): Int = input.read().also { if (it < 0) throw EOFException() }

        /** Reads until the server closes. [onBytes] gets data as it arrives; returning false stops reading. */
        fun read(onText: (String) -> Unit, onBytes: (Int) -> Boolean) {
            val buf = ByteArray(1 shl 16)
            val text = java.io.ByteArrayOutputStream()
            var isText = false
            while (true) {
                val b0 = byte()
                val b1 = byte()
                var len = (b1 and 127).toLong()
                if (len == 126L) len = ((byte() shl 8) or byte()).toLong()
                else if (len == 127L) { len = 0; repeat(8) { len = (len shl 8) or byte().toLong() } }
                val op = b0 and 15
                if (op == 1 || op == 2) isText = op == 1
                val keep = op >= 8 || isText
                if (keep && len > 1_000_000) throw IOException("message too long")
                val control = if (op >= 8) java.io.ByteArrayOutputStream() else null
                while (len > 0) {
                    val n = input.read(buf, 0, minOf(len, buf.size.toLong()).toInt())
                    if (n < 0) throw EOFException()
                    len -= n
                    if (control != null) control.write(buf, 0, n)
                    else if (isText) text.write(buf, 0, n)
                    else if (!onBytes(n)) return
                }
                when {
                    op == 8 -> { runCatching { sendClose() }; return }
                    op == 9 -> control!!.toByteArray().let { frame(10, it, it.size) }
                    op < 8 && isText && b0 and 128 != 0 -> { onText(text.toString("UTF-8")); text.reset() }
                }
            }
        }

        fun sendBinary(data: ByteArray, n: Int) = frame(2, data, n, scrambled = true)
        fun sendClose() = frame(8, byteArrayOf(3, -24), 2)

        /** Clients must mask what they send. Upload data is random anyway, so it counts as already masked. */
        @Synchronized
        private fun frame(op: Int, data: ByteArray, n: Int, scrambled: Boolean = false) {
            val mask = ByteArray(4).also { rnd.nextBytes(it) }
            val head = java.io.ByteArrayOutputStream(14)
            head.write(128 or op)
            when {
                n < 126 -> head.write(128 or n)
                n < 65536 -> { head.write(128 or 126); head.write(n shr 8); head.write(n and 255) }
                else -> { head.write(128 or 127); for (i in 7 downTo 0) head.write(((n.toLong() shr (8 * i)) and 255).toInt()) }
            }
            head.write(mask)
            out.write(head.toByteArray())
            if (scrambled) out.write(data, 0, n)
            else out.write(ByteArray(n) { (data[it].toInt() xor mask[it and 3].toInt()).toByte() })
            out.flush()
        }

        /** The plain connection first: closing the encrypted one can wait for data that is still going out */
        override fun close() { runCatching { raw.close() }; runCatching { s.close() } }
    }

    companion object {
        private const val AGENT = "nuladev-speedtest/0.1"
        private val RTT = Regex("\"RTT\"\\s*:\\s*(\\d+)")
        private val RECEIVED = Regex("\"BytesReceived\"\\s*:\\s*(\\d+)")
        private val ELAPSED = Regex("\"ElapsedTime\"\\s*:\\s*(\\d+)")
        fun mbps(bytes: Long, nanos: Long) = if (nanos <= 0) 0.0 else bytes * 8000.0 / nanos
        fun median(l: List<Double>): Double = if (l.isEmpty()) 0.0 else l.sorted().let { (it[(it.size - 1) / 2] + it[it.size / 2]) / 2 }
    }
}

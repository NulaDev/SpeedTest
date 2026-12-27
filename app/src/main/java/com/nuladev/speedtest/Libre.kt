package com.nuladev.speedtest

import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URI
import java.util.Random
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory
import kotlin.concurrent.thread

/** A public LibreSpeed server, from the official list at librespeed.org/backend-servers/servers.json. */
class LibreServer(val base: String, val city: String, val cityLocal: String, val owner: String, private val sub: String = "backend/") {
    val down get() = "$base$sub" + "garbage.php?ckSize=100"
    val up get() = "$base$sub" + "empty.php"
    /** How a result remembers it; M-Lab results have only the city */
    val id get() = "$city ($owner)"
}

val LIBRE = listOf(
    LibreServer("https://speedtest1.sox.rs/librespeed/", "Belgrade", "Beograd", "SOX"),
    LibreServer("https://speedtest.cesnet.cz/", "Prague", "Prag", "CESNET"),
    LibreServer("https://fra.speedtest.clouvider.net/backend/", "Frankfurt", "Frankfurt", "Clouvider", ""),
    LibreServer("https://ams.speedtest.clouvider.net/backend/", "Amsterdam", "Amsterdam", "Clouvider", ""),
)

/**
 * The transfers of a LibreSpeed test: plain web requests on several connections at once (no Android classes here).
 * The first moments don't count, because connections start slowly and fill buffers first.
 */
class Libre(private val server: LibreServer, private val tls: SSLSocketFactory, private val stopped: () -> Boolean) {
    private val open = CopyOnWriteArrayList<Socket>()
    fun close() { open.forEach { runCatching { it.close() } } }

    class Part(val mbps: Double, val bytes: Long, val pings: List<Double>)

    private inner class Link(u: URI) : AutoCloseable {
        private val raw = Socket()
        val input: InputStream
        val out: OutputStream
        init {
            val secure = u.scheme == "https"
            val port = if (u.port > 0) u.port else if (secure) 443 else 80
            open += raw
            try {
                // A small buffer, so what counts as sent has really left the phone
                raw.sendBufferSize = 256 * 1024
                raw.connect(InetSocketAddress(u.host, port), 5000)
                raw.tcpNoDelay = true
                raw.soTimeout = 7000
                val s = if (secure) (tls.createSocket(raw, u.host, port, true) as SSLSocket).apply {
                    sslParameters = sslParameters.apply { endpointIdentificationAlgorithm = "HTTPS" }
                    startHandshake()
                } else raw
                input = s.getInputStream()
                out = s.getOutputStream()
            } catch (e: Throwable) {
                close()
                throw e
            }
        }

        /** Reads the answer's first lines; true when the connection can be used again */
        fun answer(): Boolean {
            val head = StringBuilder()
            while (!head.endsWith("\r\n\r\n")) {
                val b = input.read()
                if (b < 0 || head.length > 16_384) throw IOException("bad answer")
                head.append(b.toChar())
            }
            if (head.split(' ').getOrNull(1) != "200") throw IOException("server said: " + head.lineSequence().first())
            val h = head.toString().lowercase()
            if ("connection: close" in h) return false
            val size = Regex("content-length: *(\\d+)").find(h)?.groupValues?.get(1)?.toLong()
            if (size == 0L) return true
            // An empty answer in pieces is just "0" and an empty line
            if ("transfer-encoding: chunked" in h) return "0\r\n\r\n".all { input.read() == it.code }
            return false
        }
        override fun close() { open -= raw; runCatching { raw.close() } }
    }

    private fun head(method: String, u: URI, more: String = "") =
        ("$method ${u.rawPath}${u.rawQuery?.let { "?$it" } ?: ""} HTTP/1.1\r\nHost: ${u.host}${if (u.port > 0) ":${u.port}" else ""}\r\n" +
            "User-Agent: nuladev-speedtest/0.1\r\nAccept: */*\r\n$more\r\n").toByteArray()

    fun download(seconds: Int, most: Long, address: InetSocketAddress, on: (Double, Double) -> Unit) = measure(4, seconds, 1.5, most, address, on) { bytes, done ->
        val u = URI(server.down)
        Link(u).use { l ->
            l.out.write(head("GET", u, "Connection: close\r\n"))
            l.out.flush()
            l.answer()
            val buf = ByteArray(1 shl 16)
            while (!done()) {
                val n = l.input.read(buf)
                if (n < 0) break
                bytes.addAndGet(n.toLong())
            }
        }
    }

    fun upload(seconds: Int, most: Long, on: (Double, Double) -> Unit): Part {
        val data = ByteArray(1 shl 16).also { Random().nextBytes(it) }
        // Some servers refuse big uploads; then smaller ones
        val size = AtomicInteger(20 shl 20)
        return measure(3, seconds, 2.0, most, null, on) { bytes, done ->
            val u = URI(server.up)
            Link(u).use { l ->
                do {
                    val all = size.get()
                    try {
                        l.out.write(head("POST", u, "Content-Type: application/octet-stream\r\nContent-Length: $all\r\nConnection: keep-alive\r\n"))
                        var left = all
                        while (left > 0) {
                            if (done()) return@use
                            val n = minOf(left, data.size)
                            l.out.write(data, 0, n)
                            left -= n
                            bytes.addAndGet(n.toLong())
                        }
                        l.out.flush()
                        if (!l.answer()) return@use
                    } catch (e: IOException) {
                        if (!done()) size.compareAndSet(all, 1 shl 20)
                        throw e
                    }
                } while (!done())
            }
        }
    }

    /** Runs [job] again and again on [streams] threads for [seconds]; what moves before [skip] seconds only shows, it doesn't count. */
    private fun measure(streams: Int, seconds: Int, skip: Double, most: Long, pingTo: InetSocketAddress?, on: (Double, Double) -> Unit, job: (AtomicLong, () -> Boolean) -> Unit): Part {
        val bytes = AtomicLong()
        val alive = AtomicInteger(streams)
        val over = java.util.concurrent.atomic.AtomicBoolean(false)
        val error = java.util.concurrent.atomic.AtomicReference<Throwable?>(null)
        val done = { over.get() || stopped() }
        val pings = java.util.Collections.synchronizedList(ArrayList<Double>())
        val start = System.nanoTime()
        repeat(streams) { i ->
            thread(name = "libre-$i", isDaemon = true) {
                var failed = 0
                // Not all at the same instant
                runCatching { Thread.sleep(i * 60L) }
                while (!done() && failed < 3) try { job(bytes, done); failed = 0 } catch (e: Throwable) { failed++; if (!done()) { error.set(e); runCatching { Thread.sleep(150) } } }
                alive.decrementAndGet()
            }
        }
        if (pingTo != null) thread(name = "libre-ping", isDaemon = true) {
            while (!done()) {
                runCatching {
                    Thread.sleep(300)
                    if (System.nanoTime() - start < 1_500_000_000L) return@runCatching
                    val t = System.nanoTime()
                    Socket().use { it.connect(pingTo, 3000) }
                    if (!done()) pings += (System.nanoTime() - t) / 1e6
                }
            }
        }
        var grewAt = start
        var before = 0L
        var fromT = 0L
        var fromB = 0L
        val settled = Settled(skip, skip, seconds.toDouble(), most)
        val recent = ArrayDeque<Pair<Long, Long>>().apply { add(start to 0L) }
        try {
            while (true) {
                Thread.sleep(80)
                if (stopped()) throw Engine.Stopped()
                val now = System.nanoTime()
                val b = bytes.get()
                val t = (now - start) / 1e9
                if (b > before) { before = b; grewAt = now }
                // A server that breaks halfway must not look like slow internet. On a slow line an upload moves in bigger, rarer steps.
                if (b > 0 && now - grewAt > if (pingTo != null) 3_500_000_000L else 8_000_000_000L) throw IOException("stopped halfway", error.get())
                if (fromT == 0L && t >= skip) { fromT = now; fromB = b }
                recent.addLast(now to b)
                while (recent.size > 2 && now - recent.first().first > 500_000_000L) recent.removeFirst()
                if (b > 0 && t > 0.3) {
                    val avg = if (fromT != 0L && now - fromT > 700_000_000L) Engine.mbps(b - fromB, now - fromT) else recent.first().let { (t0, b0) -> Engine.mbps(b - b0, now - t0) }
                    on(avg, recent.first().let { (t0, b0) -> Engine.mbps(b - b0, now - t0) })
                }
                settled.add(t, b)?.let { return Part(it, b, pings.toList()) }
                if (t >= seconds) {
                    if (b <= fromB) throw IOException("nothing arrived", error.get())
                    return Part(Engine.mbps(b - fromB, now - fromT), b, pings.toList())
                }
                if (alive.get() == 0 || (b == 0L && t > 6)) throw IOException("server doesn't work", error.get())
            }
        } finally {
            over.set(true)
            // Closing can block, and the result must not wait for it
            thread(isDaemon = true) { close() }
        }
    }
}

package com.example.mazdamfd.launcher

import android.os.Handler
import android.os.Looper
import android.os.Message
import android.os.SystemClock
import android.util.Log

/**
 * Direct control of the FM/AM tuner on Topway TS10 head units (UIS7862, e.g. Justnavi T10).
 * The tuner sits behind the MCU; Topway's system image exposes it through the hidden class
 * android.tw.john.TWUtil, which any app can load. It is reached by reflection so the theme still
 * builds and runs on other head units (then [open] returns null and the generic tuner is used).
 *
 * MCU messages used (community-documented for TS10):
 *  write 40448,1          audio source = radio
 *  write 40465,192,1/129  radio screen in front / in background (129 makes the MCU switch the radio off)
 *  write 1025,2,0/1       step up / down      write 1025,1,0/1  seek up / down
 *  write 1026,255,raw     tune directly       write 1026,N,band recall the radio's own preset N
 *  write 1025,255 / 1028,255 / 1030,0  ask for the current state
 *  read  1025 a1=1 band, a1=2 frequency (a2) + station name (obj), 769 radio on/off, 40448 current source
 * Frequencies: FM raw is in 10 kHz units (10230 = 102.30 MHz), AM raw is in kHz.
 */
class TopwayRadio private constructor(private val tw: Any, private val cls: Class<*>) {
    /** Called on the main thread with (frequency in kHz, station name or null). */
    var onState: ((Int, String?) -> Unit)? = null
    /** Steering wheel / panel key forwarded to the radio (message 40449): 3 next, 4 prev, 9 / 10 long press. */
    var onKey: ((Int) -> Boolean)? = null
    var freqKHz = 0; private set
    var stationName: String? = null; private set
    private var radioOn = false
    private var sourceIsRadio = false
    private var keepPlaying = false
    private var lastRestore = 0L
    private val main = Handler(Looper.getMainLooper())

    private val handler = object : Handler(Looper.getMainLooper()) {
        override fun handleMessage(m: Message) = onMessage(m)
    }

    private fun w(vararg a: Int) {
        runCatching {
            when (a.size) {
                1 -> cls.getMethod("write", Int::class.java).invoke(tw, a[0])
                2 -> cls.getMethod("write", Int::class.java, Int::class.java).invoke(tw, a[0], a[1])
                else -> cls.getMethod("write", Int::class.java, Int::class.java, Int::class.java).invoke(tw, a[0], a[1], a[2])
            }
        }.onFailure { Log.w(TAG, "write ${a.toList()} failed", it) }
    }

    /** Radio on: take the audio source and keep it while the theme is in front. */
    fun start() {
        keepPlaying = true
        w(40465, 192, 1); w(40448, 1)
        w(1025, 255); w(1028, 255)
    }

    /** Radio off, like leaving the stock radio app with Back. */
    fun stop() { keepPlaying = false; w(40465, 192, 129) }

    /** Tunes to [kHz] (FM 87500..108000, AM 531..1602). */
    fun tune(kHz: Int) { w(1026, 255, if (kHz >= 30000) kHz / 10 else kHz) }

    fun step(up: Boolean) = w(1025, 2, if (up) 0 else 1)
    fun seek(up: Boolean) = w(1025, 1, if (up) 0 else 1)

    fun close() {
        runCatching { cls.getMethod("removeHandler", String::class.java).invoke(tw, TAG) }
        runCatching { cls.getMethod("stop").invoke(tw) }
        runCatching { cls.getMethod("close").invoke(tw) }
    }

    private fun onMessage(m: Message) {
        when (m.what) {
            1025 -> if (m.arg1 == 2) {
                val raw = m.arg2
                val k = if (raw >= 6000) raw * 10 else raw
                if (k != freqKHz) { freqKHz = k; stationName = null }
                (m.obj as? String)?.trim()?.takeIf { it.isNotEmpty() }?.let { stationName = it }
                onState?.invoke(freqKHz, stationName)
            }
            769 -> { radioOn = m.arg1 != 0; if (!radioOn) guard() }
            40449 -> onKey?.invoke(m.arg1)
            40448 -> { sourceIsRadio = m.arg1 == 1; if (!sourceIsRadio) keepPlaying = false }
        }
    }

    /** The MCU sometimes switches the radio off when another app comes to the front; switch it back on once. */
    private fun guard() {
        if (!keepPlaying) return
        main.postDelayed({
            val now = SystemClock.elapsedRealtime()
            if (radioOn || !keepPlaying || now - lastRestore < 8000) return@postDelayed
            lastRestore = now
            w(40465, 192, 1); w(40448, 1)
        }, 500)
    }

    companion object {
        private const val TAG = "MazdaMFDRadio"
        private val IDS = shortArrayOf(769, 1025, 1026, 1028, 1029, 1030, 40448.toShort(), 40449.toShort())

        /** Connects to the Topway MCU, or returns null when this is not a Topway unit. */
        fun open(): TopwayRadio? = runCatching {
            val cls = Class.forName("android.tw.john.TWUtil")
            val tw = cls.getConstructor(Int::class.java).newInstance(1)
            cls.getMethod("open", ShortArray::class.java).invoke(tw, IDS)
            cls.getMethod("start").invoke(tw)
            val r = TopwayRadio(tw, cls)
            cls.getMethod("addHandler", String::class.java, Handler::class.java).invoke(tw, TAG, r.handler)
            r
        }.onFailure { Log.i(TAG, "no Topway tuner: $it") }.getOrNull()
    }
}

package com.gyj99.socket5android.tunnel

import com.gyj99.socket5android.utils.Logger
import java.io.FileOutputStream
import java.io.OutputStream

/**
 * Thread-safe wrapper for writing IP packets back into the TUN fd.
 */
class TunWriter(private val out: OutputStream) {

    private val lock = Object()

    fun write(packet: ByteArray) {
        synchronized(lock) {
            try {
                out.write(packet)
                out.flush()
            } catch (e: Exception) {
                Logger.d("TunWriter: write error: ${e.message}")
            }
        }
    }
}

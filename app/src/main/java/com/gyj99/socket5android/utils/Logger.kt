package com.gyj99.socket5android.utils

import android.util.Log

object Logger {
    private const val TAG = "Socket5Android"
    private var debugMode = false

    fun setDebug(enabled: Boolean) {
        debugMode = enabled
    }

    fun d(msg: String) {
        if (debugMode) Log.d(TAG, msg)
    }

    fun i(msg: String) {
        Log.i(TAG, msg)
    }

    fun w(msg: String, t: Throwable? = null) {
        if (t != null) Log.w(TAG, msg, t) else Log.w(TAG, msg)
    }

    fun e(msg: String, t: Throwable? = null) {
        if (t != null) Log.e(TAG, msg, t) else Log.e(TAG, msg)
    }
}

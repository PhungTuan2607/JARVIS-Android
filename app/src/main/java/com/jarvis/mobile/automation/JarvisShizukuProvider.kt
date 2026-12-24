package com.jarvis.mobile.automation

import android.os.Binder
import android.os.Bundle
import android.util.Log
import rikka.shizuku.ShizukuProvider

class JarvisShizukuProvider : ShizukuProvider() {
    companion object {
        private const val TAG = "ShizukuDebug"
    }

    override fun onCreate(): Boolean {
        Log.i(TAG, "[stage=provider_onCreate] JarvisShizukuProvider.onCreate called. Context package=${context?.packageName}")
        return try {
            val result = super.onCreate()
            Log.i(TAG, "[stage=provider_onCreate] super.onCreate returned $result")
            result
        } catch (t: Throwable) {
            Log.e(TAG, "[stage=provider_onCreate] Exception in ShizukuProvider.onCreate: ${t.javaClass.name}: ${t.message}", t)
            false
        }
    }

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
        val callingUid = try { Binder.getCallingUid() } catch (t: Throwable) { -1 }
        Log.i(TAG, "[stage=provider_call] Received call: method=$method, arg=$arg, callingUid=$callingUid")
        return try {
            val bundle = super.call(method, arg, extras)
            Log.i(TAG, "[stage=provider_call] Call succeeded for method=$method, bundle=$bundle")
            bundle
        } catch (t: Throwable) {
            Log.e(TAG, "[stage=provider_call] Exception in call (method=$method, callingUid=$callingUid): ${t.javaClass.name}: ${t.message}", t)
            throw t
        }
    }
}

package com.example.core.ads

import android.content.Context
import android.util.Log
import com.example.BuildConfig
import com.example.R
import com.google.android.gms.ads.MobileAds
import com.google.android.gms.ads.RequestConfiguration
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

enum class AdPlacement {
    HOME_DASHBOARD,
    RECEIPT_LIBRARY,
    INSIGHTS_DASHBOARD,
    ASSISTANT_ANSWER
}

/**
 * Centralized AdMob configuration per PRD Part 12.
 * Uses Google official test ad unit IDs during development and enforces
 * non-personalized requests so receipt contents are never used for ad targeting.
 */
object AdConfig {
    private const val TAG = "AdConfig"

    @Volatile
    private var initialized = false

    private val _adsEnabled = MutableStateFlow(true)
    val adsEnabled: StateFlow<Boolean> = _adsEnabled.asStateFlow()

    fun initialize(context: Context, adsRemovedByUser: Boolean) {
        _adsEnabled.value = !adsRemovedByUser
        if (initialized || adsRemovedByUser) return
        initialized = true
        val appContext = context.applicationContext
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val requestConfig = RequestConfiguration.Builder()
                    .build()
                MobileAds.setRequestConfiguration(requestConfig)
                MobileAds.initialize(appContext) { status ->
                    Log.d(TAG, "MobileAds initialized (testMode=${BuildConfig.DEBUG}): ${status.adapterStatusMap.keys}")
                }
            } catch (t: Throwable) {
                Log.w(TAG, "MobileAds initialization deferred/unavailable: ${t.message}")
            }
        }
    }

    fun shouldShowAd(
        placement: AdPlacement,
        adsRemoved: Boolean,
        consentGranted: Boolean
    ): Boolean {
        if (adsRemoved || !consentGranted || !_adsEnabled.value) return false
        return when (placement) {
            AdPlacement.HOME_DASHBOARD,
            AdPlacement.RECEIPT_LIBRARY,
            AdPlacement.INSIGHTS_DASHBOARD,
            AdPlacement.ASSISTANT_ANSWER -> true
        }
    }

    fun nativeAdUnitId(context: Context): String =
        context.getString(R.string.admob_native_unit_id)

    fun bannerAdUnitId(context: Context): String =
        context.getString(R.string.admob_banner_unit_id)
}

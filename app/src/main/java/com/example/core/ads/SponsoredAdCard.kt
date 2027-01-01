package com.example.core.ads

import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button as AndroidButton
import android.widget.LinearLayout
import android.widget.TextView
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.google.ads.mediation.admob.AdMobAdapter
import com.google.android.gms.ads.AdListener
import com.google.android.gms.ads.AdLoader
import com.google.android.gms.ads.AdRequest
import com.google.android.gms.ads.AdSize
import com.google.android.gms.ads.AdView
import com.google.android.gms.ads.LoadAdError
import com.google.android.gms.ads.nativead.NativeAd
import com.google.android.gms.ads.nativead.NativeAdView

/**
 * Displays an explicitly labeled AdMob Native Ad (or non-personalized Banner fallback)
 * only on approved placements (Home, Receipts, Insights, Assistant after answer).
 */
@Composable
fun SponsoredAdCard(
    placement: AdPlacement,
    adsRemoved: Boolean,
    consentGranted: Boolean,
    modifier: Modifier = Modifier
) {
    if (!AdConfig.shouldShowAd(placement, adsRemoved, consentGranted)) return
    val context = LocalContext.current
    val isPreview = LocalInspectionMode.current

    var loadedNativeAd by remember(placement) { mutableStateOf<NativeAd?>(null) }
    var useBannerFallback by remember(placement) { mutableStateOf(false) }

    LaunchedEffect(adsRemoved) {
        if (!isPreview) {
            AdConfig.initialize(context.applicationContext, adsRemoved)
        }
    }

    DisposableEffect(placement, isPreview) {
        if (isPreview) return@DisposableEffect onDispose {}
        var activeAd: NativeAd? = null
        try {
            val extras = Bundle().apply { putString("npa", "1") }
            val request = AdRequest.Builder()
                .addNetworkExtrasBundle(AdMobAdapter::class.java, extras)
                .build()
            val loader = AdLoader.Builder(context, AdConfig.nativeAdUnitId(context))
                .forNativeAd { ad ->
                    activeAd?.destroy()
                    activeAd = ad
                    loadedNativeAd = ad
                }
                .withAdListener(object : AdListener() {
                    override fun onAdFailedToLoad(error: LoadAdError) {
                        useBannerFallback = true
                    }
                })
                .build()
            loader.loadAd(request)
        } catch (_: Throwable) {
            useBannerFallback = true
        }
        onDispose {
            activeAd?.destroy()
        }
    }

    val headlineColor = MaterialTheme.colorScheme.onSurface.toArgb()
    val bodyColor = MaterialTheme.colorScheme.onSurfaceVariant.toArgb()
    val ctaBgColor = MaterialTheme.colorScheme.primary.toArgb()
    val ctaTextColor = MaterialTheme.colorScheme.onPrimary.toArgb()

    Card(
        modifier = modifier
            .fillMaxWidth()
            .testTag("sponsored_ad_${placement.name.lowercase()}"),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = MaterialTheme.colorScheme.tertiaryContainer
                ) {
                    Text(
                        text = "Ad • Sponsored",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onTertiaryContainer,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                    )
                }
                Text(
                    text = "Non-personalized",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(modifier = Modifier.height(10.dp))

            val ad = loadedNativeAd
            if (ad != null) {
                AndroidView(
                    modifier = Modifier.fillMaxWidth(),
                    factory = { ctx ->
                        val adView = NativeAdView(ctx).apply {
                            layoutParams = ViewGroup.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.WRAP_CONTENT
                            )
                        }
                        val container = LinearLayout(ctx).apply {
                            orientation = LinearLayout.VERTICAL
                            layoutParams = ViewGroup.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.WRAP_CONTENT
                            )
                        }
                        val headline = TextView(ctx).apply {
                            textSize = 16f
                            setTextColor(headlineColor)
                        }
                        val body = TextView(ctx).apply {
                            textSize = 14f
                            setTextColor(bodyColor)
                            setPadding(0, 8, 0, 12)
                        }
                        val cta = AndroidButton(ctx).apply {
                            setBackgroundColor(ctaBgColor)
                            setTextColor(ctaTextColor)
                            gravity = Gravity.CENTER
                        }
                        container.addView(headline)
                        container.addView(body)
                        container.addView(cta)
                        adView.addView(container)
                        adView.headlineView = headline
                        adView.bodyView = body
                        adView.callToActionView = cta
                        adView
                    },
                    update = { adView ->
                        (adView.headlineView as? TextView)?.text = ad.headline.orEmpty()
                        val bodyView = adView.bodyView as? TextView
                        if (ad.body.isNullOrBlank()) {
                            bodyView?.visibility = android.view.View.GONE
                        } else {
                            bodyView?.visibility = android.view.View.VISIBLE
                            bodyView?.text = ad.body
                        }
                        val ctaView = adView.callToActionView as? AndroidButton
                        if (ad.callToAction.isNullOrBlank()) {
                            ctaView?.visibility = android.view.View.GONE
                        } else {
                            ctaView?.visibility = android.view.View.VISIBLE
                            ctaView?.text = ad.callToAction
                        }
                        adView.setNativeAd(ad)
                    }
                )
            } else if (!isPreview && useBannerFallback) {
                var bannerAdView by remember { mutableStateOf<AdView?>(null) }
                DisposableEffect(Unit) {
                    onDispose { bannerAdView?.destroy() }
                }
                AndroidView(
                    modifier = Modifier.fillMaxWidth(),
                    factory = { ctx ->
                        AdView(ctx).apply {
                            setAdSize(AdSize.BANNER)
                            adUnitId = AdConfig.bannerAdUnitId(ctx)
                            layoutParams = ViewGroup.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.WRAP_CONTENT
                            )
                            runCatching {
                                val extras = Bundle().apply { putString("npa", "1") }
                                loadAd(
                                    AdRequest.Builder()
                                        .addNetworkExtrasBundle(AdMobAdapter::class.java, extras)
                                        .build()
                                )
                            }
                            bannerAdView = this
                        }
                    }
                )
            } else {
                Text(
                    text = "AdMob Test Ad Slot",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

package com.hapuya.android.money

import android.app.Activity
import android.os.Bundle
import com.google.ads.mediation.admob.AdMobAdapter
import com.google.android.gms.ads.AdListener
import com.google.android.gms.ads.AdLoader
import com.google.android.gms.ads.AdRequest
import com.google.android.gms.ads.LoadAdError
import com.google.android.gms.ads.MobileAds
import com.google.android.gms.ads.nativead.NativeAd
import com.google.android.gms.ads.nativead.NativeAdOptions
import com.google.android.ump.ConsentRequestParameters
import com.google.android.ump.UserMessagingPlatform
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Ads on the free plan (PRD F12): small native cards in the inbox and the Today card only,
 * never full screen. An ad request carries nothing of the user's: no message, contact,
 * notification or reminder text, and no keywords. Ads are always non-personalised.
 * Where the law asks for consent (EEA, UK, Switzerland and some US states), Google's
 * consent form is shown first, and nothing is requested until the user has answered.
 */
interface Ads {
    /** The ad to show, or null (no ad yet, ad-free plan, or no consent). */
    val ad: StateFlow<NativeAd?>
    fun start(activity: Activity)
    /** The ad-free plan began: drop the ad at once. */
    fun stop()
    /** Shows Google's privacy options form, where the law requires one (Settings). */
    fun privacyOptions(activity: Activity) {}
    val privacyOptionsRequired: Boolean get() = false
}

/** For tests: no SDK, no network. */
class NoAds : Ads {
    override val ad = MutableStateFlow<NativeAd?>(null)
    override fun start(activity: Activity) {}
    override fun stop() {}
}

class GoogleAds(private val unitId: String, private val adFree: () -> Boolean) : Ads {
    override val ad = MutableStateFlow<NativeAd?>(null)
    private val started = AtomicBoolean(false)
    private var required = false
    override val privacyOptionsRequired get() = required

    override fun start(activity: Activity) {
        if (adFree()) return stop()
        val consent = UserMessagingPlatform.getConsentInformation(activity)
        consent.requestConsentInfoUpdate(activity, ConsentRequestParameters.Builder().build(), {
            UserMessagingPlatform.loadAndShowConsentFormIfRequired(activity) {
                required = consent.privacyOptionsRequirementStatus ==
                    com.google.android.ump.ConsentInformation.PrivacyOptionsRequirementStatus.REQUIRED
                if (consent.canRequestAds()) load(activity)
            }
        }, { if (consent.canRequestAds()) load(activity) })
    }

    override fun privacyOptions(activity: Activity) {
        UserMessagingPlatform.showPrivacyOptionsForm(activity) {}
    }

    private fun load(activity: Activity) {
        if (adFree() || ad.value != null) return
        val app = activity.applicationContext
        if (started.compareAndSet(false, true)) MobileAds.initialize(app) {}
        val loader = AdLoader.Builder(app, unitId)
            .forNativeAd { n -> if (adFree()) n.destroy() else { ad.value?.destroy(); ad.value = n } }
            .withAdListener(object : AdListener() { override fun onAdFailedToLoad(e: LoadAdError) {} })
            .withNativeAdOptions(NativeAdOptions.Builder().setAdChoicesPlacement(NativeAdOptions.ADCHOICES_TOP_RIGHT).build())
            .build()
        // Non-personalised, and no content: the request has no keywords, URLs or text from the phone.
        loader.loadAd(AdRequest.Builder().addNetworkExtrasBundle(AdMobAdapter::class.java, Bundle().apply { putString("npa", "1") }).build())
    }

    override fun stop() {
        ad.value?.destroy()
        ad.value = null
    }
}

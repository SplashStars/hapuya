package com.hapuya.android.ui

import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.viewinterop.AndroidView
import com.google.android.gms.ads.nativead.NativeAd
import com.google.android.gms.ads.nativead.NativeAdView
import com.hapuya.android.Graph
import com.hapuya.android.core.t

/** A small native ad, clearly marked "Ad". Shown on the free plan only, in the inbox and Today card. */
@Composable
fun AdSlot(g: Graph, modifier: Modifier = Modifier) {
    val adFree by g.billing.adFree.collectAsState()
    val ad by g.ads.ad.collectAsState()
    val n = ad
    if (adFree || n == null || g.noAds()) return
    val c = MaterialTheme.colorScheme
    val fg = c.onSurface.toArgb(); val sub = c.onSurfaceVariant.toArgb(); val bg = c.surfaceContainerLow.toArgb()
    val accent = c.primary.toArgb(); val onAccent = c.onPrimary.toArgb()
    val label = t("Ad")
    AndroidView(
        modifier = modifier.fillMaxWidth().testTag("ad"),
        factory = { ctx ->
            fun dp(v: Int) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), ctx.resources.displayMetrics).toInt()
            val view = NativeAdView(ctx)
            val row = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(14), dp(12), dp(14), dp(12))
                background = GradientDrawable().apply { cornerRadius = dp(20).toFloat(); setColor(bg) }
            }
            val icon = ImageView(ctx).apply { layoutParams = LinearLayout.LayoutParams(dp(40), dp(40)).apply { marginEnd = dp(12) } }
            val texts = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; layoutParams = LinearLayout.LayoutParams(0, -2, 1f) }
            val badge = TextView(ctx).apply { text = label; setTextColor(sub); textSize = 11f; tag = "badge" }
            val head = TextView(ctx).apply { setTextColor(fg); textSize = 15f; maxLines = 1 }
            val body = TextView(ctx).apply { setTextColor(sub); textSize = 13f; maxLines = 2 }
            val cta = Button(ctx).apply {
                setTextColor(onAccent); isAllCaps = false; textSize = 13f
                background = GradientDrawable().apply { cornerRadius = dp(18).toFloat(); setColor(accent) }
                minHeight = dp(36); minimumHeight = dp(36); setPadding(dp(14), 0, dp(14), 0)
                layoutParams = LinearLayout.LayoutParams(-2, dp(36)).apply { marginStart = dp(8) }
            }
            texts.addView(badge); texts.addView(head); texts.addView(body)
            row.addView(icon); row.addView(texts); row.addView(cta)
            view.addView(row)
            view.iconView = icon; view.headlineView = head; view.bodyView = body; view.callToActionView = cta
            view
        },
        update = { view -> bind(view, n) },
    )
}

private fun bind(view: NativeAdView, n: NativeAd) {
    (view.headlineView as TextView).text = n.headline
    (view.bodyView as TextView).apply { text = n.body ?: ""; visibility = if (n.body.isNullOrBlank()) android.view.View.GONE else android.view.View.VISIBLE }
    (view.callToActionView as Button).apply { text = n.callToAction ?: ""; visibility = if (n.callToAction.isNullOrBlank()) android.view.View.GONE else android.view.View.VISIBLE }
    (view.iconView as ImageView).apply {
        val d = n.icon?.drawable
        setImageDrawable(d); visibility = if (d == null) android.view.View.GONE else android.view.View.VISIBLE
    }
    view.setNativeAd(n)
}

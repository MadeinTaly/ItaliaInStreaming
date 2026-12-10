package it.dogior.hadEnough

import android.content.Context
import com.lagradost.cloudstream3.plugins.CloudstreamPlugin
import com.lagradost.cloudstream3.plugins.Plugin

@CloudstreamPlugin
class AnimeSaturnPlugin : Plugin() {
    override fun load(context: Context) {
        if (it.dogior.hadEnough.GeoBlock.blocked()) return
        registerMainAPI(AnimeSaturn())
    }
}

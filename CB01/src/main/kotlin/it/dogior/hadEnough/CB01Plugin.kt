package it.dogior.hadEnough

import com.lagradost.cloudstream3.plugins.CloudstreamPlugin
import com.lagradost.cloudstream3.plugins.Plugin
import android.content.Context

@CloudstreamPlugin
class CB01Plugin: Plugin() {
    override fun load(context: Context) {
        if (it.dogior.hadEnough.GeoBlock.blocked()) return
        registerMainAPI(CB01())
    }
}
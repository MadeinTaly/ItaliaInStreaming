package it.dogior.hadEnough

import com.lagradost.cloudstream3.plugins.CloudstreamPlugin
import com.lagradost.cloudstream3.plugins.Plugin
import android.content.Context

@CloudstreamPlugin
class AltaDefinizionePlugin : Plugin() {
    override fun load(context: Context) {
        it.dogior.hadEnough.GeoBlock.watch(context)
        registerMainAPI(AltaDefinizione())
    }
}

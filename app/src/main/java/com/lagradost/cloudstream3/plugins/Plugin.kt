package com.lagradost.cloudstream3.plugins

import android.content.Context
import android.content.res.Resources

/**
 * Host implementation of the CloudStream plugin base class. The published CloudStream
 * library artifact does not include it (it lives in the CloudStream app module), so Vela
 * supplies it to keep `.cs3` extensions compiled against `com.lagradost.cloudstream3.plugins.Plugin`
 * loadable.
 */
abstract class Plugin : BasePlugin() {
    @Throws(Throwable::class)
    open fun load(context: Context) {
        load()
    }

    var resources: Resources? = null

    var openSettings: ((context: Context) -> Unit)? = null
}

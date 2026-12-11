package com.openminis.app.ui.channels

import android.webkit.CookieManager
import android.webkit.WebStorage
import androidx.webkit.WebStorageCompat
import androidx.webkit.WebViewFeature

/** Clears only the WebView storage instance owned by one channel login profile. */
internal object ChannelLoginDataCleaner {
    fun clear(storage: WebStorage, cookies: CookieManager, onComplete: () -> Unit) {
        check(supported()) { "This WebView cannot completely clear isolated login data" }
        WebStorageCompat.deleteBrowsingData(storage, Runnable(onComplete))
    }

    fun supported(): Boolean = WebViewFeature.isFeatureSupported(WebViewFeature.DELETE_BROWSING_DATA)
}

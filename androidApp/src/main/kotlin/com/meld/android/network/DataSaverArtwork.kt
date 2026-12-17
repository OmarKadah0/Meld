package com.meld.android.network

import coil3.intercept.Interceptor
import coil3.request.ImageResult
import coil3.size.Dimension
import coil3.size.Size
import com.meld.network.DataSaver

/**
 * Omar Music: on a metered network with smaller artwork chosen, artwork from the web is asked for at no more than
 * [DataSaver.SMALL_ARTWORK_PX]. The sizing step after this one turns the size into the image's address, so the small
 * images are cached apart from the full ones, which come back on Wi-Fi.
 */
internal object DataSaverArtwork : Interceptor {
    override suspend fun intercept(chain: Interceptor.Chain): ImageResult {
        val limit = DataSaver.artworkLimitPx() ?: return chain.proceed()
        val url = chain.request.data as? String
        if (url == null || !url.startsWith("http")) return chain.proceed()
        val width = (chain.size.width as? Dimension.Pixels)?.px?.coerceAtMost(limit) ?: limit
        val height = (chain.size.height as? Dimension.Pixels)?.px?.coerceAtMost(limit) ?: limit
        return chain.withSize(Size(width, height)).proceed()
    }
}

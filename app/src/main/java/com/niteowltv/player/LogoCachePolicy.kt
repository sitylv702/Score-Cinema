package com.niteowltv.player

import okhttp3.HttpUrl
import okhttp3.Interceptor
import okhttp3.Response
import java.util.Locale

/** OkHttp's disk cache includes the URL and redirect headers in its metadata. */
internal object LogoCachePolicy : Interceptor {
    private val publicParameters = setOf("w", "h", "width", "height", "size", "quality", "q", "format",
        "fmt", "fit", "crop", "scale", "dpr", "auto", "v", "version", "team", "league", "id", "color")
    private val providerPaths = setOf("live", "movie", "series", "timeshift", "get.php", "player_api.php", "xmltv.php")

    private fun privateAddress(url:HttpUrl):Boolean {
        if (url.username.isNotEmpty() || url.password.isNotEmpty()) return true
        if (url.queryParameterNames.any { it.lowercase(Locale.ROOT) !in publicParameters }) return true
        return url.pathSegments.any { it.lowercase(Locale.ROOT) in providerPaths } ||
            Vault.hasAccountPath(url.pathSegments)
    }

    override fun intercept(chain:Interceptor.Chain):Response {
        val request=chain.request()
        val response=chain.proceed(request)
        val destination=response.header("Location")?.let(request.url::resolve)
        return when {
            privateAddress(request.url) || destination?.let(::privateAddress)==true ||
                request.header("Authorization")!=null || request.header("Cookie")!=null ||
                response.header("Set-Cookie")!=null ->
                response.newBuilder().header("Cache-Control","no-store").build()
            response.isSuccessful && response.header("Cache-Control")==null && response.header("Expires")==null ->
                response.newBuilder().header("Cache-Control","private, max-age=604800").build()
            else -> response
        }
    }
}

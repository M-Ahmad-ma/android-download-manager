package com.example.myapplication.resolver

import android.content.Context
import com.example.myapplication.util.AppLog
import com.example.myapplication.util.redactUrlForLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

object SiteResolverRegistry {
    suspend fun resolve(context: Context, url: String): ResolveResult = withContext(Dispatchers.IO) {
        val started = System.currentTimeMillis()
        runCatching { android.webkit.CookieManager.getInstance().setAcceptCookie(true) }
        runCatching { android.webkit.CookieManager.getInstance().flush() }
        val site = SiteDetector.detect(url)
        if (site == null) {
            return@withContext ResolveResult.Failed(
                SupportedSite.FACEBOOK,
                url,
                "No site resolver matches this URL"
            )
        }
        AppLog.i("Resolve", "Starting ${site.displayName} resolver for ${redactUrlForLog(url)}")
        val outcome = when (site) {
            SupportedSite.YOUTUBE -> YouTubeResolver.resolve(context, url)
            SupportedSite.PINTEREST -> PinterestResolver.resolve(context, url)
            SupportedSite.FACEBOOK -> FacebookResolver.resolve(context, url)
            SupportedSite.INSTAGRAM -> InstagramResolver.resolve(context, url)
            SupportedSite.X -> XResolver.resolve(context, url)
            SupportedSite.REDDIT -> RedditResolver.resolve(context, url)
        }
        val elapsed = System.currentTimeMillis() - started
        when (outcome) {
            is ResolveResult.Success -> AppLog.i(
                "Resolve",
                "${site.displayName} success in ${elapsed}ms: " +
                    "${outcome.post.media.size} item(s) \"${outcome.post.title}\""
            )
            is ResolveResult.NeedsLogin -> AppLog.w(
                "Resolve",
                "${site.displayName} needs login in ${elapsed}ms: ${outcome.reason}"
            )
            is ResolveResult.Failed -> AppLog.w(
                "Resolve",
                "${site.displayName} failed in ${elapsed}ms: ${outcome.reason}"
            )
        }
        outcome
    }
}

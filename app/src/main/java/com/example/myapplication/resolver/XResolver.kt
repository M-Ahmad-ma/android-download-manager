package com.example.myapplication.resolver

import android.content.Context
import com.example.myapplication.util.AppLog
import com.example.myapplication.util.redactUrlForLog

private const val AREA_X = "Resolve:X"

data class XTarget(val statusId: String, val canonicalUrl: String)

fun parseXTarget(rawUrl: String): XTarget? {
    val parsed = parseSimpleUrl(rawUrl) ?: return null
    val host = parsed.host
    val isXHost = host == "x.com" || host.endsWith(".x.com") ||
        host == "twitter.com" || host.endsWith(".twitter.com")
    if (!isXHost) return null
    val match = Regex("/status(?:es)?/(\\d+)", RegexOption.IGNORE_CASE)
        .find(parsed.path)
        ?: return null
    val statusId = match.groupValues.getOrNull(1)?.takeIf { it.isNotBlank() } ?: return null
    return XTarget(
        statusId = statusId,
        canonicalUrl = "https://x.com/i/status/$statusId"
    )
}

object XResolver {
    fun resolve(context: Context, rawUrl: String): ResolveResult {
        val target = parseXTarget(rawUrl)
        if (target == null) {
            AppLog.w(AREA_X, "Could not parse X status id from ${redactUrlForLog(rawUrl)}")
            return ResolveResult.Failed(
                SupportedSite.X,
                rawUrl,
                "Not a recognized X/Twitter post link"
            )
        }
        AppLog.i(
            AREA_X,
            "Resolving X status id=${target.statusId} via yt-dlp: " +
                redactUrlForLog(target.canonicalUrl)
        )
        runCatching { android.webkit.CookieManager.getInstance().flush() }
        return when (
            val outcome = YtDlpVideoResolver.resolve(
                context = context,
                sourceUrl = target.canonicalUrl,
                site = SupportedSite.X,
                fallbackTitle = "X video ${target.statusId}"
            )
        ) {
            is YtDlpResolveOutcome.Success -> {
                AppLog.i(
                    AREA_X,
                    "X resolved: ${outcome.post.media.size} quality option(s) " +
                        "for \"${outcome.post.title}\""
                )
                ResolveResult.Success(outcome.post)
            }
            is YtDlpResolveOutcome.Failure -> {
                AppLog.w(AREA_X, "X resolution failed: ${outcome.reason}")
                if (outcome.needsLogin) {
                    ResolveResult.NeedsLogin(
                        SupportedSite.X,
                        target.canonicalUrl,
                        outcome.reason
                    )
                } else {
                    ResolveResult.Failed(
                        SupportedSite.X,
                        target.canonicalUrl,
                        outcome.reason
                    )
                }
            }
        }
    }
}

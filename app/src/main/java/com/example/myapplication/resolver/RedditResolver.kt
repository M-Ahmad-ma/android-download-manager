package com.example.myapplication.resolver

import android.content.Context
import com.example.myapplication.util.AppLog
import com.example.myapplication.util.redactUrlForLog

private const val AREA_REDDIT = "Resolve:Reddit"

data class RedditTarget(
    val postId: String,
    val canonicalUrl: String
)

fun parseRedditTarget(rawUrl: String): RedditTarget? {
    val parsed = parseSimpleUrl(rawUrl) ?: return null
    val host = parsed.host
    val isRedditHost = host == "reddit.com" || host.endsWith(".reddit.com") ||
        host == "redd.it" || host.endsWith(".redd.it")
    if (!isRedditHost) return null
    val path = parsed.path
    val commentsMatch = Regex("/comments/([A-Za-z0-9]+)", RegexOption.IGNORE_CASE)
        .find(path)
    val postId = commentsMatch?.groupValues?.getOrNull(1)
        ?.takeIf { it.isNotBlank() }
        ?: if (host == "redd.it" || host.endsWith(".redd.it")) {
            path.trim('/').substringBefore('/').takeIf { it.matches(Regex("[A-Za-z0-9]+")) }
        } else {
            null
        }
        ?: return null
    return RedditTarget(
        postId = postId,
        canonicalUrl = "https://www.reddit.com/comments/$postId/"
    )
}

object RedditResolver {
    fun resolve(context: Context, rawUrl: String): ResolveResult {
        val target = parseRedditTarget(rawUrl)
        if (target == null) {
            AppLog.w(AREA_REDDIT, "Could not parse Reddit post id from ${redactUrlForLog(rawUrl)}")
            return ResolveResult.Failed(
                SupportedSite.REDDIT,
                rawUrl,
                "Not a recognized Reddit post link"
            )
        }
        AppLog.i(
            AREA_REDDIT,
            "Resolving Reddit post id=${target.postId} via yt-dlp: " +
                redactUrlForLog(target.canonicalUrl)
        )
        runCatching { android.webkit.CookieManager.getInstance().flush() }
        return when (
            val outcome = YtDlpVideoResolver.resolve(
                context = context,
                sourceUrl = target.canonicalUrl,
                site = SupportedSite.REDDIT,
                fallbackTitle = "Reddit video ${target.postId}"
            )
        ) {
            is YtDlpResolveOutcome.Success -> {
                AppLog.i(
                    AREA_REDDIT,
                    "Reddit resolved: ${outcome.post.media.size} quality option(s) " +
                        "for \"${outcome.post.title}\""
                )
                ResolveResult.Success(outcome.post)
            }
            is YtDlpResolveOutcome.Failure -> {
                AppLog.w(AREA_REDDIT, "Reddit resolution failed: ${outcome.reason}")
                if (outcome.needsLogin) {
                    ResolveResult.NeedsLogin(
                        SupportedSite.REDDIT,
                        target.canonicalUrl,
                        outcome.reason
                    )
                } else {
                    ResolveResult.Failed(
                        SupportedSite.REDDIT,
                        target.canonicalUrl,
                        outcome.reason
                    )
                }
            }
        }
    }
}

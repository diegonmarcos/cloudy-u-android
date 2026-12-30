package com.diegonmarcos.cloudme

/**
 * #2023 the embed convention of the sites the app shows in a web view, declared ONCE (build.json::ui.lnktree_cache.embed_query.rules) instead of typed into
 * every page file: a page URL that starts with a rule's `prefix` gets `param=value` in its query (mySocials hides its floating site nav for `embed=1`).
 * The page files keep the plain public URL; [apply] is the single place the loaded URL is built, on the phone and in the web page.
 */
object EmbedUrl {
    data class Rule(val prefix: String, val param: String, val value: String)

    /** [url] with the first matching rule's parameter; unchanged when no rule matches or the query already names the parameter (whatever its value). The fragment stays last. */
    fun apply(url: String, rules: List<Rule>): String {
        val r = rules.firstOrNull { url.startsWith(it.prefix) } ?: return url
        val hash = url.indexOf('#').let { if (it < 0) url.length else it }
        val head = url.substring(0, hash); val frag = url.substring(hash)
        val q = head.indexOf('?')
        if (q >= 0 && head.substring(q + 1).split('&').any { it == r.param || it.startsWith(r.param + "=") }) return url
        return head + (if (q < 0) "?" else if (head.endsWith("?") || head.endsWith("&")) "" else "&") + r.param + "=" + r.value + frag
    }
}

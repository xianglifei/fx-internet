package com.fxinternet.android.data

data class AppPresetGroup(
    val id: String,
    val title: String,
    val packages: List<String>
)

object PresetApps {
    val groups: List<AppPresetGroup> = listOf(
        AppPresetGroup(
            id = "ai",
            title = "AI 工具",
            packages = listOf(
                "com.openai.chatgpt",
                "com.anthropic.claude",
                "com.google.android.apps.bard",
                "ai.perplexity.app.android",
                "com.poe.android",
                "ai.x.grok",
                "com.google.android.apps.ai.notebooklm"
            )
        ),
        AppPresetGroup(
            id = "social_media",
            title = "社交影音",
            packages = listOf(
                "com.google.android.youtube",
                "com.twitter.android",
                "org.telegram.messenger",
                "org.telegram.messenger.web",
                "org.thunderdog.challegram",
                "com.instagram.android",
                "com.instagram.barcelona",
                "com.reddit.frontpage",
                "com.discord",
                "com.whatsapp",
                "com.spotify.music",
                "com.netflix.mediaclient",
                "tv.twitch.android.app",
                "com.zhiliaoapp.musically",
                "com.ss.android.ugc.trill"
            )
        ),
        AppPresetGroup(
            id = "google_browser",
            title = "Google 与浏览器",
            packages = listOf(
                "com.android.chrome",
                "com.microsoft.emmx",
                "org.mozilla.firefox",
                "com.brave.browser",
                "com.google.android.googlequicksearchbox",
                "com.google.android.gm",
                "com.google.android.apps.maps",
                "com.google.android.apps.docs",
                "com.google.android.apps.photos",
                "com.android.vending",
                "com.google.android.gms",
                "com.google.android.gsf"
            )
        ),
        AppPresetGroup(
            id = "dev_work",
            title = "开发与效率",
            packages = listOf(
                "com.github.android",
                "com.termux",
                "notion.id",
                "md.obsidian",
                "com.Slack"
            )
        )
    )

    private val packageToCategory: Map<String, String> = buildMap {
        for (g in groups) {
            for (pkg in g.packages) {
                putIfAbsent(pkg, g.title)
            }
        }
    }

    fun categoryOf(packageName: String): String? = packageToCategory[packageName]
}

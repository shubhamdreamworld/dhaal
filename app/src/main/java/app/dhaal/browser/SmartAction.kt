package app.dhaal.browser

import app.dhaal.download.MediaTypes
import app.dhaal.download.YtUrl

/**
 * The toolbar's one coloured button does what the page is good for (owner chose this design,
 * "One bar", 30 Dec 2026). It always carries its word, so the change is never a guess.
 */
enum class SmartAction(val label: String) {
    /** The new-tab page: everything Dhaal can do. */
    Tools("Tools"),
    /** A video, song or photo to keep. */
    Save("Save"),
    /** An article: just the words. */
    Read("Read"),
    /** Any other page: ask Dhaal AI about it. */
    Ask("Ask");

    companion object {
        /**
         * [playing]: something is playing in the tab now. [found]: the page loaded media, played or
         * not (an article with a clip in it is still an article first). [article]: page.js counted
         * enough running text.
         */
        fun of(url: String, newTab: Boolean, playing: Boolean, found: Boolean, article: Boolean, ai: Boolean = true): SmartAction = when {
            newTab -> Tools
            playing || YtUrl.isVideoPage(url) || MediaTypes.isSocial(url) -> Save
            article -> Read
            found -> Save
            ai -> Ask
            else -> Tools
        }

        fun of(tab: Tab, ai: Boolean = true): SmartAction =
            of(tab.url, tab.isNewTab, tab.media?.playing == true, tab.mediaFound > 0 || tab.media != null, tab.article, ai)
    }
}

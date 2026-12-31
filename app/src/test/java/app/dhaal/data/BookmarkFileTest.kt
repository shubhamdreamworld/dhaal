package app.dhaal.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BookmarkFileTest {
    @Test fun outAndInAgain() {
        val all = listOf(
            BookmarkEntity("https://a.in/?x=1&y=2", "A <b> & \"c\"", 1_700_000_000_000),
            BookmarkEntity("https://b.in/", "हिंदी समाचार", 1_700_000_001_000, "News & more"),
            BookmarkEntity("https://c.in/", "it's &lt; not a tag", 1_700_000_002_000, "News & more"),
        )
        assertEquals(all, BookmarkFile.read(BookmarkFile.write(all)))
    }
    /** As Chrome writes it: its bar is no folder, a folder in a folder keeps its own name. */
    @Test fun fromChrome() {
        val got = BookmarkFile.read("""<!DOCTYPE NETSCAPE-Bookmark-file-1>
<DL><p>
    <DT><H3 ADD_DATE="1" LAST_MODIFIED="2" PERSONAL_TOOLBAR_FOLDER="true">Bookmarks bar</H3>
    <DL><p>
        <DT><A HREF="https://one.com/" ADD_DATE="1700000000" ICON="data:image/png;base64,AAA">One &#39;1&#39;</A>
        <DT><H3>Work</H3>
        <DL><p>
            <DT><A HREF="https://two.com/">Two</A>
            <DT><H3>Deep</H3>
            <DL><p>
                <DT><A HREF="http://three.com/">Three</A>
            </DL><p>
            <DT><A HREF="https://four.com/">Four</A>
        </DL><p>
        <DT><A HREF="javascript:alert(1)">Bad</A>
        <DT><A HREF="https://one.com/">Again</A>
        <DT><A HREF="https://five.com/"></A>
    </DL><p>
</DL><p>""")
        assertEquals(listOf("One '1'" to "", "Two" to "Work", "Three" to "Deep", "Four" to "Work", "https://five.com/" to ""), got.map { it.title to it.folder })
        assertEquals(1_700_000_000_000, got[0].createdAt)
    }
    @Test fun notABookmarkFile() { assertTrue(BookmarkFile.read("hello <p> world").isEmpty()) }
}

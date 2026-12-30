package app.dhaal.download

import org.junit.Assert.assertEquals
import org.junit.Test

/** Videos to Movies/Dhaal, music to Music/Dhaal, the rest to Downloads/Dhaal (owner, 30 Oct 2026). */
class StoreFolderTest {
    @Test fun byType() {
        assertEquals("Movies/Dhaal", StoreTarget.folderName("video/mp4"))
        assertEquals("Movies/Dhaal", StoreTarget.folderName("video/webm"))
        assertEquals("Music/Dhaal", StoreTarget.folderName("audio/mp4"))
        assertEquals("Music/Dhaal", StoreTarget.folderName("audio/webm"))
        assertEquals("Pictures/Dhaal", StoreTarget.folderName("image/jpeg"))
        assertEquals("Downloads/Dhaal", StoreTarget.folderName("application/pdf"))
        assertEquals("Downloads/Dhaal", StoreTarget.folderName(null))
        assertEquals("Downloads/Dhaal", StoreTarget.folderName(""))
    }
}

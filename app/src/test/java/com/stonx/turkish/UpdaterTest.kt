package com.stonx.turkish

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdaterTest {
    @Test fun versionsCompareNumberByNumber() {
        assertTrue(isNewer("0.10", "0.9")); assertTrue(isNewer("1.0", "0.99")); assertTrue(isNewer("0.6.1", "0.6"))
        assertFalse(isNewer("0.6", "0.6")); assertFalse(isNewer("0.6", "0.6.0")); assertFalse(isNewer("0.5", "0.6"))
        assertFalse(isNewer("test", "0.6"))
    }

    @Test fun readsGitHubRelease() {
        val r = releaseOf(JSONObject("""{"tag_name":"v0.7","body":"one\ntwo\n\nmore","assets":[{"name":"TurkishLectures.apk","size":5,"digest":"sha256:ab","browser_download_url":"https://x/a"}]}"""))!!
        assertEquals(Release("0.7", "one\ntwo\n\nmore", "https://x/a", 5, "ab"), r)
        assertEquals("one\ntwo", whatsNew(r.notes))
        assertNull(releaseOf(JSONObject("""{"tag_name":"v0.7","assets":[]}""")))
    }
}

package com.roamly.app.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaLinkValidatorTest {
    @Test fun acceptsInstagramPostsAndReels() {
        assertTrue(MediaLinkValidator.isAllowed("instagram", "https://www.instagram.com/reel/AbC_123/"))
        assertTrue(MediaLinkValidator.isAllowed("instagram", "https://instagram.com/p/AbC_123"))
    }
    @Test fun acceptsYouTubeVideosAndShorts() {
        assertTrue(MediaLinkValidator.isAllowed("youtube", "https://www.youtube.com/watch?v=AbC_123"))
        assertTrue(MediaLinkValidator.isAllowed("youtube", "https://youtube.com/shorts/AbC_123"))
        assertTrue(MediaLinkValidator.isAllowed("youtube", "https://youtu.be/AbC_123"))
    }
    @Test fun rejectsUnknownHostsAndUnsafeSchemes() {
        assertFalse(MediaLinkValidator.isAllowed("youtube", "https://youtube.com.evil.example/watch?v=abc"))
        assertFalse(MediaLinkValidator.isAllowed("instagram", "javascript:alert(1)"))
        assertFalse(MediaLinkValidator.isAllowed("instagram", "https://example.com/reel/abc"))
        assertFalse(MediaLinkValidator.isAllowed("youtube", "https://youtube.com/watch"))
    }
}

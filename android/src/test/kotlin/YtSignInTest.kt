import app.bbmplay.data.YtMusic
import app.bbmplay.signInHostAllowed
import org.junit.Assert.assertFalse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class YtSignInTest {
    @Test fun signedOutSendsNoCookie() {
        assertTrue(YtMusic.authHeaders(null, 1).isEmpty())
        assertTrue(YtMusic.authHeaders("VISITOR_INFO1_LIVE=x", 1).isEmpty())
    }
    @Test fun signInHostsAreExactDomainsOrSubdomains() {
        assertTrue(signInHostAllowed("google.com"))
        assertTrue(signInHostAllowed("accounts.google.com"))
        assertTrue(signInHostAllowed("music.youtube.com"))
        assertTrue(signInHostAllowed("youtube.com"))
        assertTrue(signInHostAllowed("ssl.gstatic.com"))
        assertTrue(signInHostAllowed("lh3.googleusercontent.com"))
        assertFalse(signInHostAllowed("evilgoogle.com"))
        assertFalse(signInHostAllowed("sub.evilgoogle.com"))
        assertFalse(signInHostAllowed("google.com.evil.com"))
        assertFalse(signInHostAllowed("evil-youtube.com"))
        assertFalse(signInHostAllowed("notyoutube.com"))
        assertFalse(signInHostAllowed(""))
    }
    @Test fun signedInSendsCookieAndHash() {
        val h = YtMusic.authHeaders("SAPISID=abc; SID=def", 1700000000)
        assertEquals("SAPISID=abc; SID=def", h["Cookie"])
        // SHA-1 of "1700000000 abc https://music.youtube.com"
        val hex = java.security.MessageDigest.getInstance("SHA-1")
            .digest("1700000000 abc https://music.youtube.com".toByteArray())
            .joinToString("") { "%02x".format(it) }
        assertEquals("SAPISIDHASH 1700000000_$hex", h["Authorization"])
    }
}

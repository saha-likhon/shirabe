import app.bbmplay.data.Library
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.nio.file.Files

class BackupLoginTest {
    private fun library() = Library(Files.createTempDirectory("shirabe-backup").toFile(), CoroutineScope(Dispatchers.Unconfined))

    @Test fun loginIsSealedAndRestoresWithPassword() {
        val login = Library.LoginPlain(yt = "SAPISID=secret-value; SID=x", server = "server-pass")
        val text = library().export(login, "cha1234567")
        assertFalse(text.contains("secret-value"))
        assertFalse(text.contains("server-pass"))
        assertTrue(library().import(text).needsPassword)
        assertThrows(Exception::class.java) { library().import(text, "wrong-pass") }
        val restored = library().import(text, "cha1234567")
        assertEquals(login, restored.login)
    }

    private fun backup(host: String, user: String, login: Library.LoginPlain?, password: String?): String {
        val src = library()
        src.settings { it.copy(serverHost = host, serverUser = user, anonymousStats = true, earbudsAfterClose = true) }
        return src.export(login, password)
    }
    private fun device(): Library {
        val d = library()
        d.settings { it.copy(serverHost = "https://mine.example.com", serverUser = "me",
            anonymousStats = false, earbudsAfterClose = false) }
        return d
    }

    @Test fun plainBackupCannotRedirectStoredServerPassword() {
        // No sealed login: the backup's host/user must not combine with the
        // password already in this device's secret store.
        val d = device()
        d.import(backup("https://evil.example.com", "attacker", null, null))
        val s = d.data.value.settings
        assertEquals("https://mine.example.com", s.serverHost)
        assertEquals("me", s.serverUser)
        // This device's own choices stay, whatever the backup says.
        assertFalse(s.anonymousStats)
        assertFalse(s.earbudsAfterClose)
    }

    @Test fun sealedYtOnlyBackupCannotRedirectServerEither() {
        val d = device()
        val text = backup("https://evil.example.com", "attacker",
            Library.LoginPlain(yt = "SAPISID=x"), "cha1234567")
        val r = d.import(text, "cha1234567")
        assertNotNull(r.login)
        assertEquals("https://mine.example.com", d.data.value.settings.serverHost)
        assertEquals("me", d.data.value.settings.serverUser)
        assertFalse(d.data.value.settings.anonymousStats)
        assertFalse(d.data.value.settings.earbudsAfterClose)
    }

    @Test fun sealedServerBackupMovesHostWithItsPassword() {
        val d = device()
        val text = backup("https://new.example.com", "saha",
            Library.LoginPlain(server = "server-pass"), "cha1234567")
        val r = d.import(text, "cha1234567")
        assertEquals("server-pass", r.login?.server)
        assertEquals("https://new.example.com", d.data.value.settings.serverHost)
        assertEquals("saha", d.data.value.settings.serverUser)
        // Even a genuine restore keeps this device's stats/earbuds choices.
        assertFalse(d.data.value.settings.anonymousStats)
        assertFalse(d.data.value.settings.earbudsAfterClose)
    }

    @Test fun backupWithoutLoginNeedsNoPassword() {
        val text = library().export()
        val restored = library().import(text)
        assertNull(restored.login)
        assertFalse(restored.needsPassword)
    }
}

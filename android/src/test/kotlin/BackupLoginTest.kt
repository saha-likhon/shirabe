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
        val text = library().export(login, "cha1234")
        assertFalse(text.contains("secret-value"))
        assertFalse(text.contains("server-pass"))
        assertTrue(library().import(text).needsPassword)
        assertThrows(Exception::class.java) { library().import(text, "wrong-pass") }
        val restored = library().import(text, "cha1234")
        assertEquals(login, restored.login)
    }

    @Test fun backupWithoutLoginNeedsNoPassword() {
        val text = library().export()
        val restored = library().import(text)
        assertNull(restored.login)
        assertFalse(restored.needsPassword)
    }
}

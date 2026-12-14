package cleaninglady

import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermissions
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class FileSecretsTest {
    private val dir = Files.createTempDirectory("secrets")
    private val file = dir.resolve("api-key").toFile()
    private val secrets = FileSecrets(file)

    @AfterTest
    fun tearDown() {
        dir.toFile().deleteRecursively()
    }

    @Test
    fun eachAccountHasItsOwnKey() {
        secrets.write("http://old:11434", "old-key")
        secrets.write("http://new:11434", "new-key")

        // As PreferencesSettings does when the URL changes: the new URL's key is written, then the old one's deleted.
        secrets.delete("http://old:11434")

        assertEquals("new-key", secrets.read("http://new:11434"))
        assertNull(secrets.read("http://old:11434"))
        assertEquals(PosixFilePermissions.fromString("rw-------"), Files.getPosixFilePermissions(file.toPath()))
    }

    @Test
    fun aKeyWithAnyCharacterReadsBackTheSame() {
        secrets.write("http://localhost:11434", "a=b:c #d\\e")

        assertEquals("a=b:c #d\\e", FileSecrets(file).read("http://localhost:11434"))
    }

    @Test
    fun aFileFromBeforeIsReadAsTheKeyUntilTheNextChange() {
        file.writeText("legacy-key\n")

        assertEquals("legacy-key", secrets.read("http://localhost:11434"))
        secrets.write("http://other:11434", "other-key")
        assertNull(secrets.read("http://localhost:11434"))
        assertEquals("other-key", secrets.read("http://other:11434"))
    }
}

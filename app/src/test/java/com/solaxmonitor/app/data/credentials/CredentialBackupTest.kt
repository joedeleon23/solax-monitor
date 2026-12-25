package com.solaxmonitor.app.data.credentials

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class CredentialBackupTest {
    private val url = "https://openapi-eu.solaxcloud.com"
    private val password = "correct horse battery"

    private fun backup(baseUrl: String = url) =
        CredentialBackup.encrypt(Credentials(baseUrl, "FAKE-ID", "FAKE-SECRET"), password.toCharArray())

    @Test
    fun `the plant name survives, and data from before it existed still opens`() {
        val old = Json.decodeFromString<Credentials>("""{"baseUrl":"a","clientId":"b","clientSecret":"c"}""")
        assertEquals("", old.plantName)
        val file = CredentialBackup.encrypt(Credentials(url, "a", "b", "FAKE-PLANT"), password.toCharArray())
        assertEquals("FAKE-PLANT", CredentialBackup.decrypt(file, password.toCharArray())?.plantName)
    }

    @Test
    fun `the right password restores all three values`() {
        val restored = CredentialBackup.decrypt(backup(), password.toCharArray())
        assertNotNull(restored)
        assertEquals(listOf(url, "FAKE-ID", "FAKE-SECRET"), restored!!.run { listOf(baseUrl, clientId, clientSecret) })
    }

    @Test
    fun `a wrong password or a changed file restores nothing`() {
        val file = backup()
        assertNull(CredentialBackup.decrypt(file, "correct horse batterz".toCharArray()))
        assertNull(CredentialBackup.decrypt(file, CharArray(0)))
        for (position in listOf(0, 25, 40, file.size - 1)) {
            val changed = file.copyOf().also { it[position] = (it[position] + 1).toByte() }
            assertNull("Changed byte $position", CredentialBackup.decrypt(changed, password.toCharArray()))
        }
    }

    @Test
    fun `files that are not backups are refused`() {
        for (size in listOf(0, 10, 48, 200, CredentialBackup.MAX_FILE_BYTES + 1)) {
            assertNull(CredentialBackup.decrypt(ByteArray(size), password.toCharArray()))
        }
    }

    @Test
    fun `the file shows no credentials and differs each time`() {
        val text = backup().toString(Charsets.ISO_8859_1)
        for (value in listOf("FAKE-ID", "FAKE-SECRET", "solaxcloud")) assertFalse(text.contains(value))
        assertFalse(backup().contentEquals(backup()))
    }

    @Test
    fun `a backup cannot send the secret to another server`() {
        assertNull(CredentialBackup.decrypt(backup("https://evil.example"), password.toCharArray()))
    }

    @Test
    fun `a short password is refused`() {
        assertThrows(IllegalArgumentException::class.java) {
            CredentialBackup.encrypt(Credentials(url, "a", "b"), "short".toCharArray())
        }
    }
}

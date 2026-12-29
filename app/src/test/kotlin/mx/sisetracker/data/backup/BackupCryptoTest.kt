package mx.sisetracker.data.backup

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import kotlin.random.Random
import mx.sisetracker.data.backup.BackupException.Reason
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Test

class BackupCryptoTest {
    private val password = "caballo pila grapa".toCharArray()

    private fun seal(data: ByteArray, password: CharArray = this.password): ByteArray {
        val out = ByteArrayOutputStream()
        BackupCrypto.encrypt(out, password, iterations = 1_000).use { it.write(data) }
        return out.toByteArray()
    }

    private fun open(sealed: ByteArray, password: CharArray = this.password): ByteArray =
        BackupCrypto.decrypt(ByteArrayInputStream(sealed), password).use { it.readBytes() }

    private fun failure(sealed: ByteArray, password: CharArray = this.password): Reason =
        assertThrows(BackupException::class.java) { open(sealed, password) }.reason

    @Test
    fun `any size comes back as it was, chunk edges included`() {
        val chunk = BackupCrypto.CHUNK_BYTES
        for (size in listOf(0, 1, chunk - 1, chunk, chunk + 1, 3 * chunk, 3 * chunk + 17)) {
            val data = Random(size).nextBytes(size)
            assertArrayEquals("$size bytes", data, open(seal(data)))
        }
    }

    @Test
    fun `the same data never seals to the same file, and none of it shows`() {
        val data = "Juan Pérez ".repeat(100).toByteArray()
        val sealed = seal(data)
        assertFalse(sealed.contentEquals(seal(data)))
        assertFalse("Juan" in String(sealed, Charsets.ISO_8859_1))
    }

    @Test
    fun `an accent typed as one character or two is the same password`() {
        assertArrayEquals(byteArrayOf(7), open(seal(byteArrayOf(7), "camión".toCharArray()), "camio\u0301n".toCharArray()))
    }

    @Test
    fun `the wrong password, another file and a newer format are told apart`() {
        val sealed = seal(byteArrayOf(1, 2, 3))
        assertEquals(Reason.WRONG_PASSWORD, failure(sealed, "caballo pila grapas".toCharArray()))
        assertEquals(Reason.NOT_A_BACKUP, failure("%PDF-1.7 no es un respaldo, es otro archivo".toByteArray()))
        assertEquals(Reason.NOT_A_BACKUP, failure(ByteArray(0)))
        assertEquals(Reason.TOO_NEW, failure(sealed.copyOf().also { it[6] = (BackupCrypto.VERSION + 1).toByte() }))
    }

    @Test
    fun `a chunk changed, missing, moved or cut off is noticed`() {
        val chunk = BackupCrypto.CHUNK_BYTES + 16
        val header = 35
        val sealed = seal(Random(1).nextBytes(3 * BackupCrypto.CHUNK_BYTES))
        val chunks = List(3) { sealed.copyOfRange(header + it * chunk, header + (it + 1) * chunk) }
        val start = sealed.copyOf(header)

        assertEquals(Reason.DAMAGED, failure(sealed.copyOf().also { it[header + chunk + 5] = (it[header + chunk + 5] + 1).toByte() }))
        assertEquals(Reason.DAMAGED, failure(start + chunks[0] + chunks[1]))
        assertEquals(Reason.DAMAGED, failure(start + chunks[0] + chunks[2]))
        assertEquals(Reason.DAMAGED, failure(start + chunks[0] + chunks[2] + chunks[1]))
        assertEquals(Reason.DAMAGED, failure(sealed.copyOf(sealed.size - 1)))
        assertEquals(Reason.DAMAGED, failure(sealed + 0))
    }

    @Test
    fun `a made-up iteration count isn't obeyed`() {
        assertEquals(Reason.DAMAGED, failure(seal(byteArrayOf(1)).also { it[7] = 0x7F }))
    }
}

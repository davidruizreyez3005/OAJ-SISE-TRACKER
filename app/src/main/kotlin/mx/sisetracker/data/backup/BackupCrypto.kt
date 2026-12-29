package mx.sisetracker.data.backup

import java.io.DataInputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.security.GeneralSecurityException
import java.security.SecureRandom
import java.text.Normalizer
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/** Why a backup can't be read. */
class BackupException(val reason: Reason, cause: Throwable? = null) : IOException(reason.name, cause) {
    enum class Reason {
        /** The file isn't one of this app's backups. */
        NOT_A_BACKUP,

        /** Made by a later version of the app. */
        TOO_NEW,

        /** The first chunk doesn't open: almost always the password. */
        WRONG_PASSWORD,

        /** It opens, but part of it is missing or changed. */
        DAMAGED,
    }
}

/**
 * The backup file's encryption, with a key derived from the user's password.
 *
 * Header (35 bytes, big endian): "SISEBK", version, PBKDF2 iterations (int),
 * salt (16), nonce prefix (7), and a zero byte. Then chunks of up to
 * [CHUNK_BYTES] of data, each sealed with AES-256-GCM under the nonce
 * `prefix | chunk number (int) | 1 for the last chunk, else 0` and the
 * header as associated data. So chunks can't be reordered, dropped, cut off
 * or moved to another file, and neither direction holds the whole file in
 * memory.
 */
internal object BackupCrypto {
    /** 1: cases. */
    const val VERSION_CASES = 1

    /** 2: also sentencias, which apps before 0.7.0 would drop without a word; they refuse it instead. */
    const val VERSION = 2
    const val CHUNK_BYTES = 64 * 1024

    /** OWASP's 2023 figure for PBKDF2-HMAC-SHA256; a second or so on a phone. */
    const val ITERATIONS = 600_000

    private const val MAX_ITERATIONS = 10_000_000
    private const val TAG_BYTES = 16
    private const val SALT_BYTES = 16
    private const val PREFIX_BYTES = 7
    private const val NONCE_BYTES = 12
    private const val HEADER_BYTES = 35
    private val magic = "SISEBK".toByteArray(Charsets.US_ASCII)

    /** Encrypts what's written to it into [out]. [OutputStream.close] seals the last chunk. */
    fun encrypt(
        out: OutputStream,
        password: CharArray,
        iterations: Int = ITERATIONS,
        version: Int = VERSION,
    ): OutputStream {
        val random = SecureRandom()
        val salt = ByteArray(SALT_BYTES).also(random::nextBytes)
        val prefix = ByteArray(PREFIX_BYTES).also(random::nextBytes)
        val header = ByteBuffer.allocate(HEADER_BYTES)
            .put(magic).put(version.toByte()).putInt(iterations).put(salt).put(prefix).put(0)
            .array()
        out.write(header)
        return Sealing(out, Chunks(key(password, salt, iterations), prefix, header))
    }

    /** What [encrypt] wrote, checked as it's read. Fails with a [BackupException]. */
    fun decrypt(input: InputStream, password: CharArray): InputStream {
        val data = DataInputStream(input.buffered(CHUNK_BYTES))
        val header = ByteArray(HEADER_BYTES)
        try {
            data.readFully(header)
        } catch (e: EOFException) {
            throw BackupException(BackupException.Reason.NOT_A_BACKUP, e)
        }
        val fields = ByteBuffer.wrap(header)
        val start = ByteArray(magic.size).also(fields::get)
        if (!start.contentEquals(magic)) throw BackupException(BackupException.Reason.NOT_A_BACKUP)
        if (fields.get().toInt() !in VERSION_CASES..VERSION) throw BackupException(BackupException.Reason.TOO_NEW)
        val iterations = fields.getInt()
        // A made-up count would keep the phone busy for hours.
        if (iterations !in 1..MAX_ITERATIONS) throw BackupException(BackupException.Reason.DAMAGED)
        val salt = ByteArray(SALT_BYTES).also(fields::get)
        val prefix = ByteArray(PREFIX_BYTES).also(fields::get)
        return Opening(data, Chunks(key(password, salt, iterations), prefix, header))
    }

    /** The same accented letter can be typed as one character or two: both give the same key. */
    private fun key(password: CharArray, salt: ByteArray, iterations: Int): SecretKey {
        val normalized = Normalizer.normalize(String(password), Normalizer.Form.NFC).toCharArray()
        val spec = PBEKeySpec(normalized, salt, iterations, 256)
        try {
            return SecretKeySpec(SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded, "AES")
        } finally {
            spec.clearPassword()
            normalized.fill('\u0000')
        }
    }

    private class Chunks(private val key: SecretKey, private val prefix: ByteArray, private val header: ByteArray) {
        private val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        var number = 0
            private set

        fun run(mode: Int, data: ByteArray, size: Int, last: Boolean): ByteArray {
            val nonce = ByteBuffer.allocate(NONCE_BYTES).put(prefix).putInt(number).put(if (last) 1 else 0).array()
            cipher.init(mode, key, GCMParameterSpec(TAG_BYTES * 8, nonce))
            cipher.updateAAD(header)
            number++
            return cipher.doFinal(data, 0, size)
        }
    }

    private class Sealing(private val out: OutputStream, private val chunks: Chunks) : OutputStream() {
        private val buffer = ByteArray(CHUNK_BYTES)
        private var size = 0
        private var closed = false

        override fun write(b: Int) = write(byteArrayOf(b.toByte()), 0, 1)

        override fun write(b: ByteArray, off: Int, len: Int) {
            var from = off
            var left = len
            while (left > 0) {
                // A full buffer goes out only when more follows: the last chunk is sealed as the last.
                if (size == CHUNK_BYTES) seal(last = false)
                val count = minOf(left, CHUNK_BYTES - size)
                b.copyInto(buffer, size, from, from + count)
                size += count
                from += count
                left -= count
            }
        }

        private fun seal(last: Boolean) {
            out.write(chunks.run(Cipher.ENCRYPT_MODE, buffer, size, last))
            size = 0
        }

        override fun close() {
            if (closed) return
            closed = true
            out.use { seal(last = true) }
        }
    }

    private class Opening(private val input: InputStream, private val chunks: Chunks) : InputStream() {
        private val sealed = ByteArray(CHUNK_BYTES + TAG_BYTES)
        private var chunk = ByteArray(0)
        private var position = 0
        private var ended = false

        /** The byte after the chunk just read, to tell whether that was the last one. */
        private var ahead = -1
        private var started = false

        override fun read(): Int {
            val one = ByteArray(1)
            return if (read(one, 0, 1) < 0) -1 else one[0].toInt() and 0xFF
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (len == 0) return 0
            while (position == chunk.size) {
                if (ended) return -1
                open()
            }
            val count = minOf(len, chunk.size - position)
            chunk.copyInto(b, off, position, position + count)
            position += count
            return count
        }

        private fun open() {
            if (!started) ahead = input.read()
            started = true
            var size = 0
            if (ahead >= 0) sealed[size++] = ahead.toByte()
            while (size < sealed.size) {
                val count = input.read(sealed, size, sealed.size - size)
                if (count < 0) break
                size += count
            }
            ahead = if (size == sealed.size) input.read() else -1
            val first = chunks.number == 0
            try {
                chunk = chunks.run(Cipher.DECRYPT_MODE, sealed, size, last = ahead < 0)
            } catch (e: GeneralSecurityException) {
                throw BackupException(if (first) BackupException.Reason.WRONG_PASSWORD else BackupException.Reason.DAMAGED, e)
            }
            position = 0
            ended = ahead < 0
        }

        override fun close() = input.close()
    }
}

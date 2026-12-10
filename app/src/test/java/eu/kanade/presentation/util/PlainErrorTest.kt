package eu.kanade.presentation.util

import eu.kanade.tachiyomi.network.HttpException
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

class PlainErrorTest {

    @Test
    fun `no network is offline`() {
        assertEquals(PlainErrorKind.OFFLINE, UnknownHostException("x").toPlainErrorKind(isOnline = false))
        assertEquals(PlainErrorKind.OFFLINE, IOException("boom").toPlainErrorKind(isOnline = false))
    }

    @Test
    fun `unknown host with a network is a busy site, not offline`() {
        assertEquals(PlainErrorKind.BUSY, UnknownHostException("x").toPlainErrorKind(isOnline = true))
    }

    @Test
    fun `http errors`() {
        assertEquals(PlainErrorKind.BUSY, HttpException(503).toPlainErrorKind(isOnline = true))
        assertEquals(PlainErrorKind.BUSY, HttpException(403).toPlainErrorKind(isOnline = true))
        assertEquals(PlainErrorKind.NOT_FOUND, HttpException(404).toPlainErrorKind(isOnline = true))
    }

    @Test
    fun `timeouts and wrapped causes are found`() {
        assertEquals(PlainErrorKind.TIMEOUT, SocketTimeoutException().toPlainErrorKind(isOnline = true))
        val wrapped = RuntimeException("source failed", SocketTimeoutException())
        assertEquals(PlainErrorKind.TIMEOUT, wrapped.toPlainErrorKind(isOnline = true))
    }

    @Test
    fun `anything else is generic and never leaks the raw message`() {
        val kind = IllegalStateException("java.lang.NullPointerException at a.b.c").toPlainErrorKind(isOnline = true)
        assertEquals(PlainErrorKind.GENERIC, kind)
    }
}

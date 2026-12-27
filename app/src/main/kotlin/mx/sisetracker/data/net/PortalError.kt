package mx.sisetracker.data.net

import java.io.IOException
import java.net.SocketTimeoutException
import javax.net.ssl.SSLException
import kotlin.coroutines.cancellation.CancellationException
import mx.sisetracker.core.ParseLocation
import mx.sisetracker.core.SiseParseException

/** Why a portal request failed, as far as the user needs to know. */
enum class PortalError {
    /** No connection. */
    NETWORK,

    /** The portal is overloaded: it didn't answer in time, or its answer can't be trusted ([PortalBusyException]). */
    BUSY,

    /** The secure connection couldn't be verified (e.g. a certificate chain the device doesn't trust). */
    SECURE_CONNECTION,

    /** The portal answered with an HTTP error. */
    SERVER,

    /** The page didn't look as expected: the portal may have changed. */
    UNEXPECTED_PAGE,
}

sealed interface PortalResult<out T> {
    data class Ok<T>(val value: T) : PortalResult<T>

    /** [location] is set for [PortalError.UNEXPECTED_PAGE]: where the page broke, free of case text. */
    data class Failed(val error: PortalError, val location: ParseLocation? = null) : PortalResult<Nothing>
}

/** Runs a portal call, mapping its expected failures to [PortalError]. */
suspend fun <T> portalCall(block: suspend () -> T): PortalResult<T> =
    try {
        PortalResult.Ok(block())
    } catch (e: CancellationException) {
        throw e
    } catch (e: SiseHttpException) {
        PortalResult.Failed(PortalError.SERVER)
    } catch (e: SSLException) {
        PortalResult.Failed(PortalError.SECURE_CONNECTION)
    } catch (e: PortalBusyException) {
        PortalResult.Failed(PortalError.BUSY)
    } catch (e: SocketTimeoutException) {
        PortalResult.Failed(PortalError.BUSY)
    } catch (e: IOException) {
        PortalResult.Failed(PortalError.NETWORK)
    } catch (e: SiseParseException) {
        PortalResult.Failed(PortalError.UNEXPECTED_PAGE, e.location)
    }

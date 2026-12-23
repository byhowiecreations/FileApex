package com.fileapex.cloud

import com.fileapex.platform.OAuthCodeResult
import com.fileapex.util.cancellableCatching
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.call
import io.ktor.server.application.serverConfig
import io.ktor.server.cio.CIO
import io.ktor.server.engine.EmbeddedServer
import io.ktor.server.engine.connector
import io.ktor.server.engine.embeddedServer
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import io.ktor.server.routing.routing
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout

/**
 * Desktop OAuth loopback on a fixed port so the Web OAuth client can register an exact redirect URI.
 * Uses Ktor CIO (shipped in FileApex.app), not jdk.httpserver, which jpackage omits by default.
 */
internal object DesktopOAuthLoopbackServer {
    private const val START_TIMEOUT_MS = 5_000L
    private var engine: EmbeddedServer<*, *>? = null

    fun start(
        port: Int = DESKTOP_OAUTH_LOOPBACK_PORT,
        onCallback: (OAuthCodeResult) -> Unit
    ): String {
        stop()
        val redirectUri = DESKTOP_OAUTH_LOOPBACK_REDIRECT_URI
        val server = embeddedServer(CIO, configure = {
            connector {
                this.host = "127.0.0.1"
                this.port = port
            }
        }, rootConfig = serverConfig {
            // Bind errors are surfaced via resolvedConnectors(); without this they also reach the thread's uncaught handler.
            parentCoroutineContext = CoroutineExceptionHandler { _, _ -> }
            module {
                routing {
                    get("/callback") {
                        val params = call.request.queryParameters
                        onCallback(
                            OAuthCodeResult(
                                code = params["code"],
                                state = params["state"],
                                error = params["error"]
                            )
                        )
                        call.respondText(SUCCESS_HTML, ContentType.Text.Html, HttpStatusCode.OK)
                        stop()
                    }
                }
            }
        })
        try {
            server.start(wait = false)
            runBlocking(Dispatchers.IO) {
                withTimeout(START_TIMEOUT_MS) { server.engine.resolvedConnectors() }
            }
        } catch (timeout: TimeoutCancellationException) {
            abandon(server)
            throw IllegalStateException(
                "OAuth loopback did not finish binding 127.0.0.1:$port, close any app using that port and retry",
                timeout
            )
        } catch (error: Exception) {
            abandon(server)
            val reason = generateSequence<Throwable>(error) { it.cause }.firstOrNull { it !is CancellationException }
                ?: error
            throw IllegalStateException(
                "OAuth loopback could not bind 127.0.0.1:$port, close any app using that port and retry",
                reason
            )
        }
        engine = server
        return redirectUri
    }

    private fun abandon(server: EmbeddedServer<*, *>) {
        cancellableCatching("DesktopOAuthLoopbackServer: stopping failed engine") {
            server.stop(gracePeriodMillis = 0, timeoutMillis = 250)
        }
    }

    fun stop() {
        engine?.stop(gracePeriodMillis = 0, timeoutMillis = 1_000)
        engine = null
    }

    private const val SUCCESS_HTML =
        "<!DOCTYPE html><html><head><meta charset=\"utf-8\"><title>FileApex</title></head>" +
            "<body style=\"font-family:system-ui;text-align:center;margin-top:3rem\">" +
            "<h2>Signed in</h2><p>You can close this tab and return to FileApex.</p></body></html>"
}

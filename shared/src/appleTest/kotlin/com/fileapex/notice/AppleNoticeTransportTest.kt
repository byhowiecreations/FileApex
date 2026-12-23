package com.fileapex.notice

import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.cio.CIO
import io.ktor.server.engine.embeddedServer
import io.ktor.server.response.header
import io.ktor.server.response.respond
import io.ktor.server.response.respondBytes
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import io.ktor.server.routing.routing
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertIs

class AppleNoticeTransportTest {
    private fun withServer(block: suspend (base: String, transport: NoticeTransport) -> Unit) = runBlocking<Unit> {
        val server = embeddedServer(CIO, host = "127.0.0.1", port = 0) {
            routing {
                get("/ok") {
                    if (call.request.headers[HttpHeaders.IfNoneMatch] == "\"v1\"") call.respond(HttpStatusCode.NotModified)
                    else { call.response.header(HttpHeaders.ETag, "\"v1\""); call.respondText("notice-body") }
                }
                get("/moved") { call.response.header(HttpHeaders.Location, "/ok"); call.respond(HttpStatusCode.Found) }
                get("/away") { call.response.header(HttpHeaders.Location, "http://localhost:1/ok"); call.respond(HttpStatusCode.Found) }
                get("/loop") { call.response.header(HttpHeaders.Location, "/loop"); call.respond(HttpStatusCode.Found) }
                get("/huge") { call.respondBytes(ByteArray(NoticeEnvelopeParser.MAX_FILE_BYTES + 10)) }
                get("/missing") { call.respond(HttpStatusCode.NotFound) }
            }
        }
        server.start(wait = false)
        val port = server.engine.resolvedConnectors().first().port
        try {
            block("http://127.0.0.1:$port", createNoticeTransport(NoticeUrlPolicy("127.0.0.1", httpsOnly = false)))
        } finally {
            server.stop(100, 500)
        }
    }

    @Test fun anOkAnswerCarriesTheBodyAndTheEtag() = withServer { base, transport ->
        val ok = assertIs<NoticeHttpResponse.Ok>(transport.get("$base/ok", null))
        assertContentEquals("notice-body".encodeToByteArray(), ok.body)
        assertEquals("\"v1\"", ok.etag)
    }

    @Test fun anUnchangedFileAnswersNotModified() = withServer { base, transport ->
        assertIs<NoticeHttpResponse.NotModified>(transport.get("$base/ok", "\"v1\""))
    }

    @Test fun aRedirectOnTheSameHostIsFollowedButOneToAnotherHostOrALoopFails() = withServer { base, transport ->
        assertIs<NoticeHttpResponse.Ok>(transport.get("$base/moved", null))
        assertIs<NoticeHttpResponse.Failed>(transport.get("$base/away", null))
        assertIs<NoticeHttpResponse.Failed>(transport.get("$base/loop", null))
    }

    @Test fun anOversizedBodyAnErrorStatusAndAnUnreachableServerAllFail() = withServer { base, transport ->
        assertIs<NoticeHttpResponse.Failed>(transport.get("$base/huge", null))
        assertIs<NoticeHttpResponse.Failed>(transport.get("$base/missing", null))
        assertIs<NoticeHttpResponse.Failed>(transport.get("http://127.0.0.1:1/ok", null))
    }

    @Test fun aUrlOutsideThePolicyIsNeverRequested() = withServer { base, _ ->
        assertIs<NoticeHttpResponse.Failed>(createNoticeTransport(NoticeUrlPolicy("127.0.0.1")).get("$base/ok", null))
    }
}

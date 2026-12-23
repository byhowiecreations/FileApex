@file:OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)

package com.fileapex.notice

import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
import platform.Foundation.NSData
import platform.Foundation.NSHTTPURLResponse
import platform.Foundation.NSMutableURLRequest
import platform.Foundation.NSURL
import platform.Foundation.NSURLRequest
import platform.Foundation.NSURLRequestReloadIgnoringLocalCacheData
import platform.Foundation.NSURLResponse
import platform.Foundation.NSURLSession
import platform.Foundation.NSURLSessionConfiguration
import platform.Foundation.NSURLSessionDataDelegateProtocol
import platform.Foundation.NSURLSessionDataTask
import platform.Foundation.NSURLSessionResponseAllow
import platform.Foundation.NSURLSessionResponseCancel
import platform.Foundation.NSURLSessionTask
import platform.Foundation.dataTaskWithRequest
import platform.Foundation.setValue
import platform.darwin.NSObject
import platform.posix.memcpy
import kotlinx.io.IOException

actual fun createNoticeTransport(policy: NoticeUrlPolicy): NoticeTransport = AppleNoticeTransport(policy)

private const val MAX_REDIRECTS = 2
private const val TIMEOUT_SECONDS = 10.0

/**
 * NSURLSession with the system trust store. The only request header is `If-None-Match`; redirects are never followed
 * by the session, they are re-checked against the policy here. The body is cut off the moment it passes the cap.
 */
private class AppleNoticeTransport(private val policy: NoticeUrlPolicy) : NoticeTransport {
    override suspend fun get(url: String, etag: String?): NoticeHttpResponse {
        var target = url
        repeat(MAX_REDIRECTS + 1) {
            if (!policy.allows(target)) return NoticeHttpResponse.Failed
            val answer = fetch(target, etag) ?: return NoticeHttpResponse.Failed
            when (answer.status) {
                304 -> return NoticeHttpResponse.NotModified
                200 -> return NoticeHttpResponse.Ok(answer.body, answer.etag)
                301, 302, 307, 308 -> target = resolve(target, answer.location ?: return NoticeHttpResponse.Failed) ?: return NoticeHttpResponse.Failed
                else -> return NoticeHttpResponse.Failed
            }
        }
        return NoticeHttpResponse.Failed
    }

    private fun resolve(base: String, location: String): String? =
        NSURL.URLWithString(location, relativeToURL = NSURL.URLWithString(base))?.absoluteURL?.absoluteString

    private class Answer(val status: Int, val body: ByteArray, val etag: String?, val location: String?)

    private suspend fun fetch(url: String, etag: String?): Answer? = suspendCancellableCoroutine { continuation ->
        val target = NSURL.URLWithString(url)
        if (target == null) {
            continuation.resumeWith(Result.success(null))
            return@suspendCancellableCoroutine
        }
        val request = NSMutableURLRequest.requestWithURL(target, NSURLRequestReloadIgnoringLocalCacheData, TIMEOUT_SECONDS)
        if (etag != null) request.setValue(etag, forHTTPHeaderField = "If-None-Match")
        val delegate = NoticeSessionDelegate(continuation)
        val configuration = NSURLSessionConfiguration.ephemeralSessionConfiguration.also {
            it.timeoutIntervalForRequest = TIMEOUT_SECONDS
            it.timeoutIntervalForResource = TIMEOUT_SECONDS
            it.HTTPShouldSetCookies = false
        }
        val session = NSURLSession.sessionWithConfiguration(configuration, delegate, null)
        val task: NSURLSessionDataTask = session.dataTaskWithRequest(request)
        continuation.invokeOnCancellation { task.cancel(); session.invalidateAndCancel() }
        task.resume()
        session.finishTasksAndInvalidate()
    }

    private class NoticeSessionDelegate(private val continuation: CancellableContinuation<Answer?>) : NSObject(), NSURLSessionDataDelegateProtocol {
        private var status = 0
        private var etag: String? = null
        private var location: String? = null
        private val body = ArrayList<ByteArray>()
        private var size = 0
        private var tooBig = false
        private var done = false

        private fun finish(answer: Answer?) {
            if (done) return
            done = true
            continuation.resumeWith(Result.success(answer))
        }

        override fun URLSession(session: NSURLSession, dataTask: NSURLSessionDataTask, didReceiveResponse: NSURLResponse, completionHandler: (platform.Foundation.NSURLSessionResponseDisposition) -> Unit) {
            val http = didReceiveResponse as? NSHTTPURLResponse
            if (http == null) {
                completionHandler(NSURLSessionResponseCancel)
                return finish(null)
            }
            status = http.statusCode.toInt()
            etag = http.allHeaderFields["Etag"] as? String ?: http.allHeaderFields["ETag"] as? String
            location = http.allHeaderFields["Location"] as? String
            val declared = http.expectedContentLength
            if (declared > NoticeEnvelopeParser.MAX_FILE_BYTES) {
                tooBig = true
                completionHandler(NSURLSessionResponseCancel)
                return finish(null)
            }
            completionHandler(NSURLSessionResponseAllow)
        }

        override fun URLSession(session: NSURLSession, dataTask: NSURLSessionDataTask, didReceiveData: NSData) {
            val bytes = ByteArray(didReceiveData.length.toInt())
            if (bytes.isNotEmpty()) bytes.usePinned { memcpy(it.addressOf(0), didReceiveData.bytes, didReceiveData.length) }
            size += bytes.size
            if (size > NoticeEnvelopeParser.MAX_FILE_BYTES) {
                tooBig = true
                dataTask.cancel()
                return finish(null)
            }
            body.add(bytes)
        }

        override fun URLSession(session: NSURLSession, task: NSURLSessionTask, willPerformHTTPRedirection: NSHTTPURLResponse, newRequest: NSURLRequest, completionHandler: (NSURLRequest?) -> Unit) {
            location = willPerformHTTPRedirection.allHeaderFields["Location"] as? String
            status = willPerformHTTPRedirection.statusCode.toInt()
            completionHandler(null)
        }

        override fun URLSession(session: NSURLSession, task: NSURLSessionTask, didCompleteWithError: platform.Foundation.NSError?) {
            if (tooBig) return finish(null)
            if (didCompleteWithError != null && status !in setOf(301, 302, 307, 308)) return finish(null)
            val all = ByteArray(size)
            var offset = 0
            for (chunk in body) { chunk.copyInto(all, offset); offset += chunk.size }
            finish(Answer(status, all, etag, location))
        }
    }
}

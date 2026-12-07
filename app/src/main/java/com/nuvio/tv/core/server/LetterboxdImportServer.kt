package com.nuvio.tv.core.server

import android.content.Context
import com.nuvio.tv.R
import fi.iki.elonen.NanoHTTPD
import java.io.ByteArrayInputStream

/** The phone page for spec 6's import: the user picks Letterboxd's export ZIP and it comes to the TV. */
class LetterboxdImportServer(
    private val context: Context,
    private val onUpload: (ByteArray) -> Boolean,
    private val logoProvider: () -> ByteArray?,
    port: Int
) : NanoHTTPD(port) {

    override fun serve(session: IHTTPSession): Response = when {
        session.method == Method.GET && session.uri == "/" -> newFixedLengthResponse(
            Response.Status.OK,
            "text/html; charset=utf-8",
            uploadWebPage(
                context,
                title = R.string.web_letterboxd_import_title,
                subtitle = R.string.web_letterboxd_import_subtitle,
                choose = R.string.web_letterboxd_import_choose,
                done = R.string.web_letterboxd_import_received,
                error = R.string.web_letterboxd_import_error,
                accept = ".zip",
                endpoint = "/api/letterboxd"
            )
        )
        session.method == Method.GET && session.uri == "/logo.png" -> logoProvider()
            ?.let { newFixedLengthResponse(Response.Status.OK, "image/png", ByteArrayInputStream(it), it.size.toLong()) }
            ?: notFound()
        session.method == Method.POST && session.uri == "/api/letterboxd" -> handleUpload(session)
        else -> notFound()
    }

    private fun handleUpload(session: IHTTPSession): Response {
        val length = session.headers["content-length"]?.toLongOrNull()
        if (length == null || length <= 0 || length > MAX_BYTES) return status(Response.Status.BAD_REQUEST)
        val bytes = ByteArray(length.toInt())
        var offset = 0
        while (offset < bytes.size) {
            val read = session.inputStream.read(bytes, offset, bytes.size - offset)
            if (read <= 0) break
            offset += read
        }
        return status(if (offset == bytes.size && onUpload(bytes)) Response.Status.OK else Response.Status.BAD_REQUEST)
    }

    private fun status(status: Response.Status) = newFixedLengthResponse(status, MIME_PLAINTEXT, status.description)
    private fun notFound() = status(Response.Status.NOT_FOUND)

    companion object {
        // Letterboxd's export is a few hundred KB even for thousands of films.
        private const val MAX_BYTES = 50L * 1024 * 1024

        fun startOnAvailablePort(
            context: Context,
            onUpload: (ByteArray) -> Boolean,
            logoProvider: () -> ByteArray?,
            startPort: Int = 8106,
            maxAttempts: Int = 10
        ): LetterboxdImportServer? {
            for (port in startPort until startPort + maxAttempts) {
                val server = LetterboxdImportServer(context, onUpload, logoProvider, port)
                if (runCatching { server.start(SOCKET_READ_TIMEOUT, false) }.isSuccess) return server
            }
            return null
        }
    }
}

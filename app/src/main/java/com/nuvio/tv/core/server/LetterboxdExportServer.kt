package com.nuvio.tv.core.server

import fi.iki.elonen.NanoHTTPD

/** Hands the Letterboxd CSV to a phone on the same network (spec 6): the QR opens it as a download. */
class LetterboxdExportServer(private val csv: () -> String, port: Int) : NanoHTTPD(port) {

    override fun serve(session: IHTTPSession): Response {
        if (session.method != Method.GET || session.uri != "/") {
            return newFixedLengthResponse(Response.Status.NOT_FOUND, MIME_PLAINTEXT, "Not found")
        }
        return newFixedLengthResponse(Response.Status.OK, "text/csv; charset=utf-8", csv()).apply {
            addHeader("Content-Disposition", "attachment; filename=\"interval-letterboxd.csv\"")
            addHeader("Cache-Control", "no-store")
        }
    }

    companion object {
        fun startOnAvailablePort(csv: () -> String, startPort: Int = 8096, maxAttempts: Int = 10): LetterboxdExportServer? {
            for (port in startPort until startPort + maxAttempts) {
                val server = LetterboxdExportServer(csv, port)
                if (runCatching { server.start(SOCKET_READ_TIMEOUT, false) }.isSuccess) return server
            }
            return null
        }
    }
}

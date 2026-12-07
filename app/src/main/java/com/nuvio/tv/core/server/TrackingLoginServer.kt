package com.nuvio.tv.core.server

import fi.iki.elonen.NanoHTTPD
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import java.util.concurrent.atomic.AtomicInteger

/**
 * A tiny LAN web page for signing in to a tracking site from a phone, so nobody types a password
 * with a TV remote. The page lives under a random one-time [secret] path (it is in the QR code),
 * allows a handful of attempts, and [onConnected] fires after the first success so the caller can stop it.
 *
 * Plain HTTP on the home network: the secret path and short lifetime are the protection.
 */
class TrackingLoginServer(
    private val siteName: String,
    private val identifierLabel: String,
    private val secret: String,
    private val login: suspend (identifier: String, password: String) -> String?,
    private val onConnected: () -> Unit,
    port: Int = 0
) : NanoHTTPD(port) {
    private val failures = AtomicInteger(0)

    @Volatile
    private var connected = false

    override fun serve(session: IHTTPSession): Response {
        val path = session.uri.trimEnd('/')
        return when {
            session.method == Method.GET && path == "/$secret" -> html(page())
            session.method == Method.POST && path == "/$secret/login" -> handleLogin(session)
            else -> newFixedLengthResponse(Response.Status.NOT_FOUND, MIME_PLAINTEXT, "Not found")
        }
    }

    private fun handleLogin(session: IHTTPSession): Response {
        if (connected) return json(Response.Status.OK, JSONObject().put("ok", true))
        if (failures.get() >= MAX_FAILURES) {
            return json(
                Response.Status.TOO_MANY_REQUESTS,
                JSONObject().put("error", "Too many attempts. Start again from the TV.")
            )
        }
        val form = HashMap<String, String>()
        runCatching { session.parseBody(form) }
        val identifier = session.parameters["identifier"]?.firstOrNull()?.trim().orEmpty()
        val password = session.parameters["password"]?.firstOrNull().orEmpty()
        if (identifier.isEmpty() || password.isEmpty()) {
            return json(Response.Status.BAD_REQUEST, JSONObject().put("error", "Enter your $identifierLabel and password."))
        }

        val error = runBlocking { runCatching { login(identifier, password) }.getOrElse { "Could not reach $siteName. Try again." } }
        return if (error == null) {
            connected = true
            onConnected()
            json(Response.Status.OK, JSONObject().put("ok", true))
        } else {
            failures.incrementAndGet()
            json(Response.Status.OK, JSONObject().put("error", error))
        }
    }

    private fun json(status: Response.IStatus, body: JSONObject): Response =
        newFixedLengthResponse(status, "application/json; charset=utf-8", body.toString())

    private fun html(body: String): Response =
        newFixedLengthResponse(Response.Status.OK, "text/html; charset=utf-8", body)

    private fun page(): String {
        val site = escape(siteName)
        val label = escape(identifierLabel)
        return """<!doctype html><html lang="en"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1"><title>Connect $site</title>
<style>
body{margin:0;min-height:100vh;display:grid;place-items:center;background:#0b0b0f;color:#f4f4f6;font:16px system-ui,sans-serif}
main{width:min(92vw,380px)}h1{font-size:22px;margin:0 0 4px}p{color:#9a9aa6;margin:0 0 20px;font-size:14px}
label{display:block;font-size:13px;color:#b9b9c4;margin:14px 0 6px}
input{width:100%;box-sizing:border-box;padding:13px 14px;border-radius:10px;border:1px solid #2b2b36;background:#15151c;color:inherit;font-size:16px}
button{margin-top:22px;width:100%;padding:14px;border:0;border-radius:10px;background:#e50914;color:#fff;font-size:16px;font-weight:600}
button:disabled{opacity:.6}#msg{min-height:22px;margin-top:14px;font-size:14px}.err{color:#ff6b6b}.ok{color:#5fd68a}
</style></head><body><main>
<h1>Connect $site</h1><p>Sign in here and your TV will start logging what you watch.</p>
<form id="f" autocomplete="on">
<label for="i">$label</label><input id="i" name="identifier" autocomplete="username" autocapitalize="none" required>
<label for="p">Password</label><input id="p" name="password" type="password" autocomplete="current-password" required>
<button id="b" type="submit">Connect</button><div id="msg" role="status"></div></form></main>
<script>
const f=document.getElementById('f'),m=document.getElementById('msg'),b=document.getElementById('b');
f.addEventListener('submit',async e=>{e.preventDefault();b.disabled=true;m.className='';m.textContent='Connecting...';
try{const r=await fetch(location.pathname.replace(/\/$/,'')+'/login',{method:'POST',
headers:{'Content-Type':'application/x-www-form-urlencoded'},body:new URLSearchParams(new FormData(f))});
const d=await r.json();if(d.ok){m.className='ok';m.textContent='Connected. You can close this page.';f.querySelectorAll('input').forEach(x=>x.disabled=true);}
else{m.className='err';m.textContent=d.error||'Something went wrong.';b.disabled=false;}}
catch(x){m.className='err';m.textContent='Could not reach the TV. Stay on the same Wi-Fi.';b.disabled=false;}});
</script></body></html>"""
    }

    private fun escape(value: String) = value
        .replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

    companion object {
        const val MAX_FAILURES = 5
    }
}

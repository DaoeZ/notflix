package com.nuvio.tv.core.server

import fi.iki.elonen.NanoHTTPD
import fi.iki.elonen.NanoHTTPD.IHTTPSession
import fi.iki.elonen.NanoHTTPD.Response
import java.io.File

data class ReportWebStrings(
    val langTag: String,
    val title: String,
    val help: String,
    val send: String,
    val gone: String,
)

/**
 * The playback report, read on the phone. Like Match it has its own token, so its QR code never gives remote
 * control of the TV; the page leaves the TV only if the user copies it and sends it.
 */
object NotflixReportHttp {
    /** With a [file] the page offers it as a download; otherwise it shows [text] to copy. */
    class Page(val token: String, val text: String, val strings: ReportWebStrings, val file: File? = null)

    @Volatile
    var page: Page? = null

    private const val REDDIT = "https://www.reddit.com/message/compose/?to=/r/NotflixTV&subject=Playback%20report"

    fun handles(uri: String): Boolean = uri == "/report"

    fun serve(session: IHTTPSession): Response {
        val current = page
        val token = session.parms["r"]?.trim()
        val allowed = current != null && token == current.token
        val file = current?.file?.takeIf { allowed && session.parms["download"] != null && it.exists() }
        if (file != null) {
            return NanoHTTPD.newFixedLengthResponse(Response.Status.OK, "text/plain; charset=utf-8", file.inputStream(), file.length())
                .apply { addHeader("Content-Disposition", "attachment; filename=\"${file.name}\"") }
        }
        val html = if (current != null && allowed) render(current) else gone(current?.strings)
        return NanoHTTPD.newFixedLengthResponse(Response.Status.OK, "text/html; charset=utf-8", html)
    }

    private fun esc(s: String): String =
        s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

    private fun shell(lang: String, body: String): String = """
        <!doctype html>
        <html lang="${esc(lang)}">
        <head>
          <meta charset="utf-8" />
          <meta name="viewport" content="width=device-width,initial-scale=1" />
          <title>Notflix</title>
          <style>
            body{margin:0 auto;background:#0b0b0d;color:#f4f4f5;font-family:-apple-system,BlinkMacSystemFont,sans-serif;padding:24px 18px;max-width:640px;}
            h1{font-size:22px;margin:0 0 10px;color:#e50914;}
            p{font-size:15px;line-height:1.5;color:#c4c4cc;margin:0 0 16px;}
            .button{display:block;box-sizing:border-box;text-align:center;text-decoration:none;}
            button,.button{width:100%;background:#e50914;color:#fff;border:none;border-radius:10px;padding:15px;font-size:16px;font-weight:600;margin-bottom:16px;}
            textarea{width:100%;box-sizing:border-box;height:60vh;background:#18181d;border:1px solid #2e2e36;border-radius:10px;color:#d8d8de;padding:12px;font:12px/1.5 monospace;}
          </style>
        </head>
        <body>""".trimIndent() + body + "</body></html>"

    private fun gone(strings: ReportWebStrings?): String =
        shell(strings?.langTag ?: "en", "<p>${esc(strings?.gone ?: "This report is no longer available. Open it again on the TV.")}</p>")

    internal fun render(page: Page): String = shell(
        page.strings.langTag,
        if (page.file != null) """
        <h1>${esc(page.strings.title)}</h1>
        <p>${esc(page.strings.help)}</p>
        <a class="button" href="/report?r=${esc(page.token)}&amp;download=1" download>${esc(page.strings.send)}</a>
        """.trimIndent() else
        """
        <h1>${esc(page.strings.title)}</h1>
        <p>${esc(page.strings.help)}</p>
        <button onclick="send()">${esc(page.strings.send)}</button>
        <textarea id="t" readonly>${esc(page.text)}</textarea>
        <script>
          // A page served over plain http has no clipboard or share API; the old copy command still works.
          function send(){
            const t=document.getElementById('t');t.focus();t.select();t.setSelectionRange(0,t.value.length);
            document.execCommand('copy');
            window.open('$REDDIT','_blank')||(location.href='$REDDIT');
          }
        </script>
        """.trimIndent()
    )
}

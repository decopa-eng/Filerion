package com.decopa.filerion.core

fun main() {
    var checks = 0
    fun verify(ok: Boolean) { check(ok); checks++ }
    val e = requireNotNull(HttpsEndpoint.parse("HTTPS://NAS.Example/"))
    verify(e.host == "nas.example" && e.port == 443)
    verify(e.sameOrigin(requireNotNull(HttpsEndpoint.parse("https://nas.example:443"))))
    verify(!e.sameOrigin(requireNotNull(HttpsEndpoint.parse("https://nas.example:8443"))))
    val invalid = listOf("http://nas.example", "https://u:p@nas.example", "https://nas.example/path", "https://nas.example/?token=x", "https://nas.example/#x", "https://127.1", "https://127.000.0.1", "https://256.0.0.1", "https://2130706433", "https://0x7f000001", "https://nas.example.", "https://nas.example:", "https://nas.example:0443", "https://nas.example:0", "https://nas.example:65536", "https://[::1]", "https://örnek.example", "https://nas.example\n")
    for (s in invalid) verify(HttpsEndpoint.parse(s) == null)
    for (i in 0..255) {
        val ip = "192.168.1.$i"
        val endpoint = requireNotNull(HttpsEndpoint.parse("https://$ip:8443"))
        verify(endpoint.host == ip && endpoint.port == 8443)
        for (part in listOf("Türkçe dosya", "a+b.txt", "a#b", "中", "x;test")) {
            val uri = requireNotNull(endpoint.resource(listOf("root",part),false))
            verify(uri.host == ip && uri.port == 8443 && uri.scheme == "https")
            verify(uri.path == "/root/$part" && uri.rawQuery == null && uri.rawFragment == null)
        }
    }
    for (bad in listOf("", ".", "..", "a/b", "a\\b", "%2e%2e", "%252f", "a?b", "a\u202e", "／", "CON")) verify(e.resource(listOf("root",bad),false) == null)
    verify(e.resource(emptyList(),true)?.path == "/")
    verify(e.resource(emptyList(),false) == null)
    verify(e.resource(List(32) {"a"},true) != null)
    verify(e.resource(List(33) {"a"},true) == null)
    verify(e.resource(List(32) {"中".repeat(85)},true) == null)
    println("LOCAL_CONNECT_ASSERTIONS $checks passed")
}

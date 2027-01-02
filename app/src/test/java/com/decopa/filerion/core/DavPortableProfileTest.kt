package com.decopa.filerion.core

import org.junit.Assert.*
import org.junit.Test

class DavPortableProfileTest {
    @Test fun canonicalRoundTripOnlyExplicitFields() {
        val spec = requireNotNull(DavConnectionSpec.create("HTTPS://NAS.EXAMPLE:8443","/Türkçe dosya/alt/",DavAuthMode.BASIC))
        val text = DavPortableProfile.encode(spec)
        assertEquals("FILERION-WEBDAV-PROFILE-1\norigin=https://nas.example:8443\nroot=/Türkçe dosya/alt\nauth=BASIC",text)
        val decoded = requireNotNull(DavPortableProfile.decode(text))
        assertEquals(spec.rootUri,decoded.rootUri)
        assertEquals(spec.root,decoded.root)
        assertEquals(spec.authMode,decoded.authMode)
        assertEquals("DavConnectionSpec(redacted)",decoded.toString())
        assertEquals(text,DavPortableProfile.encode(decoded))
        val anonymous = requireNotNull(DavConnectionSpec.create("https://nas.example:443","/",DavAuthMode.ANONYMOUS))
        assertEquals("https://nas.example",DavPortableProfile.origin(anonymous))
        assertEquals("/",DavPortableProfile.folder(anonymous))
        assertEquals(DavAuthMode.ANONYMOUS,DavPortableProfile.decode(DavPortableProfile.encode(anonymous))?.authMode)
    }

    @Test fun malformedSecretTrustAndAuthorityFieldsRejectWholeProfile() {
        val text = DavPortableProfile.encode(requireNotNull(DavConnectionSpec.create("https://nas.example","/share",DavAuthMode.BASIC)))
        val invalid = listOf(
            "",text+"\n",text+"\npassword=secret",text+"\nusername=u",
            text+"\ntrust=forged",text+"\nprofile=other",text+"\ntoken=secret",
            text.replace("PROFILE-1","PROFILE-2"),text.replace("auth=BASIC","auth=TOKEN"),
            text.replace("origin=https://","origin=http://"),
            text.replace("nas.example","u:p@nas.example"),text.replace("nas.example","nas.example?token=x"),
            text.replace("nas.example","nas.example#token"),text.replace("nas.example","NAS.EXAMPLE"),
            text.replace("nas.example","nas.example:443"),
            text.replace("root=/share","root=/share/"),text.replace("root=/share","root=/../share"),
            text.replace("root=/share","root=/a%2fb"),text.replace("root=/share","root=/https://host"),
            text.replace("root=/share","root=/a\r"),text.replace("root=/share","root=/a\u0000b"),
            text.replace("root=/share","root=/a\norigin=https://evil.example"),
            text.replace("root=/share","unknown=/share"),text.replace("\n","\r\n"),
            "x".repeat(DavPortableProfile.MAX_CHARS+1))
        for (bad in invalid) assertNull(DavPortableProfile.decode(bad))
        assertEquals(text,DavPortableProfile.encode(requireNotNull(DavPortableProfile.decode(text))))
    }
}

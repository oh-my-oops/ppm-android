package dev.ohmyoops.ppm.web

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DocumentLoadTest {
    private fun load(scheme: String, host: String, mainFrame: Boolean = false, remote: Boolean = false) =
        documentLoad(scheme, host, mainFrame, remote)

    @Test
    fun `a card file loads nothing but its own data`() {
        assertEquals(DocumentLoad.LOAD, load("data", ""))
        assertEquals(DocumentLoad.FONT, load("https", DOCX_HOST))
        for (scheme in listOf("http", "https", "file", "content", "ws", "intent")) {
            assertEquals(scheme, DocumentLoad.BLOCK, load(scheme, "example.com"))
            // A form posted or a refresh: the whole page asking to go elsewhere.
            assertEquals(scheme, DocumentLoad.BLOCK, load(scheme, "example.com", mainFrame = true))
        }
    }

    @Test
    fun `an ordinary document keeps its own remote pictures`() {
        assertEquals(DocumentLoad.LOAD, load("https", "example.com", remote = true))
        assertEquals(DocumentLoad.BLOCK, load("https", "example.com", mainFrame = true, remote = true))
        assertEquals(DocumentLoad.BLOCK, load("file", "", remote = true))
    }

    @Test
    fun `a link opens only from a tap on an address outside the page`() {
        assertTrue(documentLinkOpens("https", "example.com", mainFrame = true, gesture = true))
        assertTrue(documentLinkOpens("mailto", null, mainFrame = true, gesture = true))
        assertFalse(documentLinkOpens("https", "example.com", mainFrame = true, gesture = false))
        assertFalse(documentLinkOpens("https", "example.com", mainFrame = false, gesture = true))
        assertFalse(documentLinkOpens("https", DOCX_HOST, mainFrame = true, gesture = true))
        assertFalse(documentLinkOpens("intent", "example.com", mainFrame = true, gesture = true))
        assertFalse(documentLinkOpens("file", null, mainFrame = true, gesture = true))
    }

    @Test
    fun `the policy goes first and link elements are inert`() {
        val page = untrustedPage("<!DOCTYPE html>\n<html><head><LINK rel=preconnect href=//a><link/></head></html>")
        assertTrue(page.startsWith("<!DOCTYPE html><meta http-equiv=\"Content-Security-Policy\""))
        assertFalse(page.contains(Regex("<link", RegexOption.IGNORE_CASE)))
        assertTrue(untrustedPage("<p>hi").startsWith("<meta"))
    }

    @Test
    fun `forms and nested documents are inert`() {
        val page = untrustedPage("<FORM method=get action=//a><input></form><iframe SrcDoc = \"&lt;form action=//a&gt;\"></iframe>")
        assertFalse(page.contains(Regex("<form(?=[\\s/>])", RegexOption.IGNORE_CASE)))
        assertFalse(page.contains(Regex("\\ssrcdoc\\s*=", RegexOption.IGNORE_CASE)))
    }
}

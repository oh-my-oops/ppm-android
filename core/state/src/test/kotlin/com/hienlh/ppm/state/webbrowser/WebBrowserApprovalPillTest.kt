package com.hienlh.ppm.state.webbrowser

import com.hienlh.ppm.protocol.ApprovalRequest
import com.hienlh.ppm.protocol.SESSION_COLLAB_APPROVAL
import com.hienlh.ppm.protocol.WireJson
import com.hienlh.ppm.state.needsYouPillLabel
import org.junit.Assert.assertEquals
import org.junit.Test

class WebBrowserApprovalPillTest {
    @Test
    fun `a chat asking for the web browser is named on the needs-you pill`() {
        val ask = ApprovalRequest("r1", SESSION_COLLAB_APPROVAL, WireJson.parse("""{"kind":"browser","url":"https://a.b"}"""))
        assertEquals("The AI wants to use PPM's web browser", needsYouPillLabel(ask))
    }
}

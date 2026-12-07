package com.nuvio.tv.ui.screens.addon

import org.junit.Assert.assertEquals
import org.junit.Test

class AddonManifestUrlTest {
    @Test
    fun `builds the manifest url from a base url`() {
        assertEquals("https://a.example/manifest.json", addonManifestUrl("https://a.example/"))
        assertEquals("https://a.example/x/manifest.json", addonManifestUrl("https://a.example/x/manifest.json"))
        assertEquals("http://192.168.1.2:8123/manifest.json?k=1", addonManifestUrl("http://192.168.1.2:8123?k=1"))
    }
}

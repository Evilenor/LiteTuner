// Copyright (c) 2026 Evilenor. All rights reserved. See LICENSE.
package com.evilenor.tuner

import com.evilenor.tuner.update.Updater
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdaterLogicTest {

    @Test
    fun validSha256() {
        assertTrue(Updater.isValidSha256("0123456789abcdef".repeat(4)))
        assertTrue(Updater.isValidSha256("0123456789ABCDEF".repeat(4)))
        assertTrue(Updater.isValidSha256("a1B2c3D4e5F60718293a4b5c6d7e8f90123456789abcdef0123456789abcdef0"))
    }

    @Test
    fun invalidSha256() {
        assertFalse(Updater.isValidSha256(null))
        assertFalse(Updater.isValidSha256(""))
        assertFalse(Updater.isValidSha256("0".repeat(63)))
        assertFalse(Updater.isValidSha256("0".repeat(65)))
        assertFalse(Updater.isValidSha256("g".repeat(64)))
        assertFalse(Updater.isValidSha256("0123456789abcdef".repeat(4) + " "))
    }

    @Test
    fun allowedHosts() {
        assertTrue(Updater.isAllowedUpdateHost("github.com"))
        assertTrue(Updater.isAllowedUpdateHost("api.github.com"))
        assertTrue(Updater.isAllowedUpdateHost("objects.githubusercontent.com"))
        assertTrue(Updater.isAllowedUpdateHost("release-assets.githubusercontent.com"))
        assertTrue(Updater.isAllowedUpdateHost("raw.githubusercontent.com"))
        assertTrue(Updater.isAllowedUpdateHost("GITHUB.COM"))
        assertTrue(Updater.isAllowedUpdateHost("github.com."))
    }

    @Test
    fun blockedHosts() {
        assertFalse(Updater.isAllowedUpdateHost(null))
        assertFalse(Updater.isAllowedUpdateHost(""))
        assertFalse(Updater.isAllowedUpdateHost("evil.com"))
        assertFalse(Updater.isAllowedUpdateHost("github.com.evil.com"))
        assertFalse(Updater.isAllowedUpdateHost("evilgithub.com"))
        assertFalse(Updater.isAllowedUpdateHost("githubusercontent.com.evil.com"))
        assertFalse(Updater.isAllowedUpdateHost("api.github.com.evil.com"))
        assertFalse(Updater.isAllowedUpdateHost("sub.github.com"))
        assertFalse(Updater.isAllowedUpdateHost("githubusercontent.evil.com"))
    }

    @Test
    fun allowedUrls() {
        assertTrue(Updater.isAllowedUpdateUrl("https://github.com/Evilenor/PencilTune/releases/download/v1.2.0/PencilTune.apk"))
        assertTrue(Updater.isAllowedUpdateUrl("https://api.github.com/repos/Evilenor/PencilTune/releases/latest"))
        assertTrue(Updater.isAllowedUpdateUrl("https://objects.githubusercontent.com/abc/PencilTune.apk"))
        assertTrue(Updater.isAllowedUpdateUrl("https://raw.githubusercontent.com/Evilenor/PencilTune/main/x"))
    }

    @Test
    fun blockedUrls() {
        assertFalse(Updater.isAllowedUpdateUrl("http://github.com/Evilenor/PencilTune/releases/download/v1.2.0/PencilTune.apk"))
        assertFalse(Updater.isAllowedUpdateUrl("https://evil.com/PencilTune.apk"))
        assertFalse(Updater.isAllowedUpdateUrl("https://github.com.evil.com/PencilTune.apk"))
        assertFalse(Updater.isAllowedUpdateUrl("https://sub.github.com/PencilTune.apk"))
        assertFalse(Updater.isAllowedUpdateUrl("ftp://github.com/PencilTune.apk"))
        assertFalse(Updater.isAllowedUpdateUrl("not a url"))
        assertFalse(Updater.isAllowedUpdateUrl(""))
    }
}

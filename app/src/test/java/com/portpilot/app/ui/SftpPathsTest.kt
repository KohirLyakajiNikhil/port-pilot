package com.portpilot.app.ui

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class SftpPathsTest {

    @Test
    fun `joinRemotePath handles root directory`() {
        assertEquals("/file.txt", joinRemotePath("/", "file.txt"))
    }

    @Test
    fun `joinRemotePath avoids duplicate slashes`() {
        assertEquals("/home/user/docs", joinRemotePath("/home/user/", "docs"))
        assertEquals("/home/user/docs", joinRemotePath("/home/user", "/docs"))
    }

    @Test
    fun `joinRemotePath defaults blank directory to root`() {
        assertEquals("/notes.md", joinRemotePath("   ", " notes.md "))
    }

    @Test
    fun `cacheFileNameFor sanitizes path separators`() {
        val name = cacheFileNameFor("a/b\\c.txt")
        assertFalse(name.contains('/'))
        assertFalse(name.contains('\\'))
        assertTrue(name.endsWith("a_b_c.txt"))
    }

    @Test
    fun `cacheFileNameFor falls back and bounds length`() {
        assertTrue(cacheFileNameFor("   ").endsWith("upload.bin"))
        val longName = "x".repeat(300)
        val cached = cacheFileNameFor(longName)
        assertEquals("sftp_upload_".length + 120, cached.length)
    }
}

package com.jarvis.mobile.automation

import org.junit.Assert.assertEquals
import org.junit.Test

class ShizukuCommandSafetyTest {

    @Test
    fun safeArgvInvocationKeepsMetacharactersInSingleArguments() {
        val args = arrayOf("input", "text", "hello; rm -rf /sdcard/pwned $(id) `id`")
        val invocation = ShizukuManager.buildSafeArgvInvocation(args)

        assertEquals(listOf("sh", "-c"), invocation.take(2))
        assertEquals("exec \"\$@\"", invocation[2])
        assertEquals("sh", invocation[3])
        assertEquals(args.toList(), invocation.drop(4))
        assertEquals(args.size + 4, invocation.size)
    }
}

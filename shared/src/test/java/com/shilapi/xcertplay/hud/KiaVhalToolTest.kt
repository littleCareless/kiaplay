package com.shilapi.xcertplay.hud
import org.junit.Assert.*
import org.junit.Test
class KiaVhalToolTest {
    @Test fun aStalledToolIsTerminatedWithinTheDeadline() {
        val start=System.nanoTime()
        assertNull(KiaVhalTool.run(listOf("/bin/sh","-c","exec sleep 5"),60))
        assertTrue("Tool must not wait for HAL forever",(System.nanoTime()-start)/1_000_000<2_000)
    }
    @Test fun positionalArgumentsCannotBecomeShellCommands() {
        val text="$(false); ' literal"
        val result=KiaVhalTool.run(listOf("/usr/bin/printf","%s",text))!!
        assertEquals(0,result.exitCode);assertEquals(text,result.output)
    }
    @Test fun runawayToolOutputIsRejected() {
        assertNull(KiaVhalTool.run(listOf("/bin/sh","-c","printf '%20000s' x")))
        assertNull(KiaVhalTool.execute("/missing/kiaplay-vhal-tool","1","0"))
    }
}

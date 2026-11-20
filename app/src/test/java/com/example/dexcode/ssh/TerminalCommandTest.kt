package com.example.dexcode.ssh

import com.example.dexcode.ui.HeaderStatus
import org.junit.Assert.assertEquals
import org.junit.Test

class TerminalCommandTest {
    private fun command(path: String) = SshSessionManager.terminalCommand(path)

    @Test fun noFolderStartsInHome() {
        assertEquals("exec \"\${SHELL:-/bin/sh}\" -l", command(""))
        assertEquals("exec \"\${SHELL:-/bin/sh}\" -l", command(" ~ "))
    }

    @Test fun homeRelativePathKeepsTildeExpandable() {
        assertEquals("cd ~/'projects/app' 2>/dev/null || cd; exec \"\${SHELL:-/bin/sh}\" -l", command("~/projects/app"))
    }

    @Test fun quotesAreEscaped() {
        assertEquals("cd '/srv/it'\\''s here' 2>/dev/null || cd; exec \"\${SHELL:-/bin/sh}\" -l", command("/srv/it's here"))
    }

    @Test fun terminalPhasesMapToStates() {
        assertEquals(HeaderStatus.State.READY, HeaderStatus.classify("Terminal loaded"))
        assertEquals(HeaderStatus.State.DISCONNECTED, HeaderStatus.classify("SSH disconnected"))
        assertEquals(HeaderStatus.State.DISCONNECTED, HeaderStatus.classify("SSH connection failed: timeout"))
        assertEquals(HeaderStatus.State.LOADING, HeaderStatus.classify("Connecting"))
    }
}

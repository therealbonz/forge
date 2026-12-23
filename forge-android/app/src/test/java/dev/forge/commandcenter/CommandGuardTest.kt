package dev.forge.commandcenter

import dev.forge.commandcenter.data.CommandGuard
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CommandGuardTest {
    @Test
    fun interceptsDestructiveCommands() {
        assertTrue(CommandGuard.requiresApproval("git push --force origin main"))
        assertTrue(CommandGuard.requiresApproval("git push -f"))
        assertTrue(CommandGuard.requiresApproval("rm -rf /var/app/tmp"))
        assertTrue(CommandGuard.requiresApproval("DROP TABLE webhook_events;"))
        assertTrue(CommandGuard.requiresApproval("systemctl restart nginx"))
        assertTrue(CommandGuard.requiresApproval("terraform destroy"))
    }

    @Test
    fun allowsSafeInspectionCommands() {
        assertFalse(CommandGuard.requiresApproval("git status"))
        assertFalse(CommandGuard.requiresApproval("ls"))
        assertFalse(CommandGuard.requiresApproval("docker ps"))
        assertFalse(CommandGuard.requiresApproval("bundle exec rspec"))
        assertFalse(CommandGuard.requiresApproval("ollama list"))
        assertFalse(CommandGuard.requiresApproval("   "))
    }
}

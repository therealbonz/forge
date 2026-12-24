package dev.forge.commandcenter

import dev.forge.commandcenter.data.ApprovalStatus
import dev.forge.commandcenter.data.ExecutionRunner
import dev.forge.commandcenter.data.TerminalHost
import dev.forge.commandcenter.data.TerminalLineKind
import dev.forge.commandcenter.ui.state.ForgeViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ForgeViewModelTest {
    private val testDispatcher = StandardTestDispatcher()

    @Before
    fun setup() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun switchingRunnerUpdatesHostAndTerminal() {
        val vm = ForgeViewModel()
        assertEquals(ExecutionRunner.VPS, vm.uiState.value.runner)

        vm.toggleRunner()

        assertEquals(ExecutionRunner.LOCAL, vm.uiState.value.runner)
        assertEquals(TerminalHost.LOCAL, vm.uiState.value.terminalHost)
    }

    @Test
    fun approvingGateDecrementsPendingCount() {
        val vm = ForgeViewModel()
        val initial = vm.uiState.value.pendingApprovalCount
        assertEquals(2, initial)

        vm.resolveApproval("apr-1", approve = true)

        assertEquals(1, vm.uiState.value.pendingApprovalCount)
        assertEquals(ApprovalStatus.APPROVED, vm.uiState.value.approvals.first { it.id == "apr-1" }.status)
    }

    @Test
    fun destructiveShellCommandTriggersSafetyGate() {
        val vm = ForgeViewModel()
        vm.runShellCommand("git push --force")
        assertNotNull(vm.uiState.value.pendingShellGuard)

        vm.cancelGuardedCommand()
        assertNull(vm.uiState.value.pendingShellGuard)
        assertEquals(TerminalLineKind.ERROR, vm.uiState.value.terminalLines.last().kind)
    }

    @Test
    fun sendingCommandCompletesSimulatedPipeline() = runTest {
        val vm = ForgeViewModel()
        val startCount = vm.uiState.value.messages.size

        vm.sendCommand("Add rate limiting to webhooks")
        assertTrue(vm.uiState.value.isOrchestrating)

        advanceUntilIdle()

        assertEquals(false, vm.uiState.value.isOrchestrating)
        assertEquals(startCount + 2, vm.uiState.value.messages.size)
    }

    @Test
    fun addingDiffReviewNotePersistsOnActiveFile() {
        val vm = ForgeViewModel()
        vm.addDiffReviewNote("Add a regression test for invalid timestamps")
        assertTrue(
            vm.uiState.value.activeDiffFile.reviewNotes.contains("Add a regression test for invalid timestamps")
        )
    }

    @Test
    fun clearActionsResetEachPageSafely() {
        val vm = ForgeViewModel()

        vm.updateDraftCommand("hello")
        vm.clearCommandPage()
        assertTrue(vm.uiState.value.messages.isEmpty())
        assertEquals("", vm.uiState.value.draftCommand)

        vm.clearAgentsPage()
        assertTrue(vm.uiState.value.agents.all { it.recentLogs.isEmpty() })

        vm.clearReviewTab(dev.forge.commandcenter.data.ReviewTab.APPROVALS)
        assertTrue(vm.uiState.value.approvals.isEmpty())

        vm.clearReviewTab(dev.forge.commandcenter.data.ReviewTab.CHANGES)
        assertTrue(vm.uiState.value.diffFiles.isEmpty())
        assertNull(vm.uiState.value.activeDiffFileOrNull)
        vm.addDiffReviewNote("should be ignored safely when empty")

        vm.clearTerminal()
        assertEquals(1, vm.uiState.value.terminalLines.size)

        vm.clearFtpForm()
        assertEquals("", vm.uiState.value.ftpConfig.host)

        vm.clearInfraConnection()
        assertEquals("", vm.uiState.value.backendUrl)
        assertEquals("", vm.uiState.value.apiToken)

        vm.clearInfraRunner()
        assertEquals(0, vm.uiState.value.latencyMs)
        assertTrue(vm.uiState.value.availableModels.isEmpty())
    }
}

package dev.forge.commandcenter

import dev.forge.commandcenter.data.BackendMode
import dev.forge.commandcenter.data.ConnectionSettings
import dev.forge.commandcenter.data.ConnectionSettingsStore
import dev.forge.commandcenter.data.ExecutionRunner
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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SettingsAndBiometricTest {
    private val testDispatcher = StandardTestDispatcher()

    private class FakeSettingsStore(var saved: ConnectionSettings? = null) : ConnectionSettingsStore {
        override suspend fun load(): ConnectionSettings? = saved
        override suspend fun save(settings: ConnectionSettings) {
            saved = settings
        }
        override suspend fun clear() {
            saved = null
        }
    }

    @Before
    fun setup() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun restoresSavedSettingsAndPersistsUpdates() = runTest {
        val store = FakeSettingsStore(
            ConnectionSettings(
                backendMode = BackendMode.DEMO,
                backendUrl = "https://forge.example.com",
                apiToken = "secret-123",
                runner = ExecutionRunner.LOCAL
            )
        )
        val vm = ForgeViewModel(settingsStore = store)
        advanceUntilIdle()

        assertEquals("https://forge.example.com", vm.uiState.value.backendUrl)
        assertEquals("secret-123", vm.uiState.value.apiToken)
        assertEquals(ExecutionRunner.LOCAL, vm.uiState.value.runner)

        vm.setRunner(ExecutionRunner.VPS)
        advanceUntilIdle()
        assertEquals(ExecutionRunner.VPS, store.saved?.runner)
    }

    @Test
    fun biometricPolicyGatesHighRiskApprovalsAndShell() {
        val vm = ForgeViewModel()
        // apr-1 is HIGH risk; apr-2 is LOW risk
        assertTrue(vm.isBiometricRequiredForApproval("apr-1"))
        assertFalse(vm.isBiometricRequiredForApproval("apr-2"))
        assertTrue(vm.isBiometricRequiredForShell())

        vm.togglePolicy("biometric")
        assertFalse(vm.isBiometricRequiredForApproval("apr-1"))
        assertFalse(vm.isBiometricRequiredForShell())
    }
}

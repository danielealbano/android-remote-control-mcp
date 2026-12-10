package com.danielealbano.androidremotecontrolmcp.ui.viewmodels

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import com.danielealbano.androidremotecontrolmcp.R
import com.danielealbano.androidremotecontrolmcp.data.model.ServerConfig
import com.danielealbano.androidremotecontrolmcp.data.model.SettingProblem.Reason.URL_INVALID
import com.danielealbano.androidremotecontrolmcp.data.model.SettingProblem.Reason.URL_NOT_HTTP
import com.danielealbano.androidremotecontrolmcp.data.model.invalidSetting
import com.danielealbano.androidremotecontrolmcp.data.repository.SettingsRepository
import com.danielealbano.androidremotecontrolmcp.ui.components.UiText
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import io.mockk.verify
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

@OptIn(ExperimentalCoroutinesApi::class)
@DisplayName("AccessViewModel")
class AccessViewModelTest {
    private val testDispatcher = UnconfinedTestDispatcher()
    private lateinit var repository: SettingsRepository
    private lateinit var configFlow: MutableStateFlow<ServerConfig>
    private lateinit var viewModel: AccessViewModel

    @BeforeEach
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        repository = mockk(relaxed = true)
        configFlow = MutableStateFlow(ServerConfig(oauthEnabled = true, bearerTokenEnabled = true))
        every { repository.serverConfig } returns configFlow
        every { repository.validatePublicUrlOverride(any()) } answers {
            val url = firstArg<String>()
            when {
                url.isBlank() || url.startsWith("http://") || url.startsWith("https://") -> Result.success(url)
                url.startsWith("ftp://") -> invalidSetting(URL_NOT_HTTP, "URL must use http or https protocol")
                else -> invalidSetting(URL_INVALID, "Invalid URL format: no protocol: $url", "no protocol: $url")
            }
        }
        viewModel = AccessViewModel(repository, testDispatcher)
    }

    @AfterEach
    fun tearDown() = Dispatchers.resetMain()

    @Test
    @DisplayName("enabling oauth calls repository")
    fun enablingOauth() =
        runTest {
            viewModel.requestSetOauthEnabled(true)
            coVerify { repository.updateOauthEnabled(true) }
        }

    @Test
    @DisplayName("disabling the last method requests confirm")
    fun disablingLastRequestsConfirm() =
        runTest {
            configFlow.value = ServerConfig(oauthEnabled = true, bearerTokenEnabled = false)
            viewModel.requestSetOauthEnabled(false)
            assertTrue(viewModel.showDisableAuthDialog.value)
            coVerify(exactly = 0) { repository.updateOauthEnabled(any()) }
        }

    @Test
    @DisplayName("confirmDisableLastAuth applies the change")
    fun confirmApplies() =
        runTest {
            configFlow.value = ServerConfig(oauthEnabled = false, bearerTokenEnabled = true)
            viewModel.requestSetBearerTokenEnabled(false)
            assertTrue(viewModel.showDisableAuthDialog.value)
            viewModel.confirmDisableLastAuth()
            assertFalse(viewModel.showDisableAuthDialog.value)
            coVerify { repository.updateBearerTokenEnabled(false) }
        }

    @Test
    @DisplayName("disabling one method while other on applies directly")
    fun disablingOneAppliesDirectly() =
        runTest {
            configFlow.value = ServerConfig(oauthEnabled = true, bearerTokenEnabled = true)
            viewModel.requestSetBearerTokenEnabled(false)
            assertFalse(viewModel.showDisableAuthDialog.value)
            coVerify { repository.updateBearerTokenEnabled(false) }
        }

    @Test
    @DisplayName("regenerate calls generateNewBearerToken")
    fun regenerate() =
        runTest {
            viewModel.regenerateBearerToken()
            coVerify { repository.generateNewBearerToken() }
        }

    @Test
    @DisplayName("valid override persists, invalid surfaces error")
    fun overrideValidation() =
        runTest {
            viewModel.setPublicUrlOverride("https://pinned.host")
            coVerify { repository.updatePublicUrlOverride("https://pinned.host") }

            viewModel.setPublicUrlOverride("not a url")
            assertEquals(
                UiText(R.string.url_error_invalid, listOf("no protocol: not a url")),
                viewModel.publicUrlOverrideError.value,
            )
            coVerify(exactly = 0) { repository.updatePublicUrlOverride("not a url") }

            viewModel.setPublicUrlOverride("ftp://host")
            assertEquals(UiText(R.string.url_error_not_http), viewModel.publicUrlOverrideError.value)

            viewModel.setPublicUrlOverride("https://pinned.host")
            assertNull(viewModel.publicUrlOverrideError.value)
        }

    @Test
    @DisplayName("copying the bearer token labels the clip in the user's language")
    fun copyBearerToken() {
        configFlow.value = configFlow.value.copy(bearerToken = "secret-token")
        val clipboard = mockk<ClipboardManager>(relaxed = true)
        val context = mockk<Context>()
        every { context.getSystemService(Context.CLIPBOARD_SERVICE) } returns clipboard
        every { context.getString(R.string.access_bearer_token_clip_label) } returns "Token di accesso"
        val clip = mockk<ClipData>()
        mockkStatic(ClipData::class)
        try {
            every { ClipData.newPlainText("Token di accesso", "secret-token") } returns clip

            viewModel.copyBearerToken(context)

            verify { clipboard.setPrimaryClip(clip) }
        } finally {
            unmockkStatic(ClipData::class)
        }
    }
}

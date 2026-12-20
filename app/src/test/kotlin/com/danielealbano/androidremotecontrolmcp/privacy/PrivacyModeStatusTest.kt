package com.danielealbano.androidremotecontrolmcp.privacy

import com.danielealbano.androidremotecontrolmcp.R
import com.danielealbano.androidremotecontrolmcp.privacy.model.ModelFileException
import com.danielealbano.androidremotecontrolmcp.privacy.model.downloadFailureText
import com.danielealbano.androidremotecontrolmcp.utils.textAsReceived
import com.danielealbano.androidremotecontrolmcp.utils.uiText
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import java.io.IOException

@DisplayName("PrivacyModeStatus")
class PrivacyModeStatusTest {
    @Test
    fun `a reason from elsewhere is shown as received`() {
        assertEquals(textAsReceived("HTTP 503"), PrivacyModeStatus.Unavailable("HTTP 503").text)
    }

    @Test
    fun `a failed download is the app's own text when it is the app's reason, else the error as received`() {
        val mismatch = uiText(R.string.privacy_reason_checksum_mismatch, "model.onnx")

        assertEquals(mismatch, downloadFailureText(ModelFileException("checksum mismatch for model.onnx", mismatch)))
        assertEquals(textAsReceived("offline"), downloadFailureText(IOException("offline")))
        assertEquals(uiText(R.string.privacy_reason_model_download_failed), downloadFailureText(IOException()))
        assertEquals(uiText(R.string.privacy_reason_model_download_failed), downloadFailureText(null))
        assertEquals(
            uiText(R.string.privacy_download_no_detail),
            downloadFailureText(IOException(), R.string.privacy_download_no_detail),
        )
    }
}

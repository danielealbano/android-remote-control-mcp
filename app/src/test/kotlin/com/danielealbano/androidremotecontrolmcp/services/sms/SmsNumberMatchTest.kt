package com.danielealbano.androidremotecontrolmcp.services.sms

import android.telephony.PhoneNumberUtils
import io.mockk.every
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import io.mockk.verify
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

/** Which stored senders and recipients a `number` filter finds. The rules of each country are Android's own. */
class SmsNumberMatchTest {
    @BeforeEach
    fun setUp() {
        mockkStatic(PhoneNumberUtils::class)
        every { PhoneNumberUtils.normalizeNumber(any()) } answers {
            firstArg<String>().filter { it.isDigit() || it == '+' }
        }
        every { PhoneNumberUtils.areSamePhoneNumber(any(), any(), any()) } returns false
    }

    @AfterEach
    fun tearDown() {
        unmockkStatic(PhoneNumberUtils::class)
    }

    @Test
    fun `the same number matches whatever its spaces, dashes and parentheses`() {
        assertTrue(matchesSmsNumber("+15555550167", "+15555550167", "US"))
        assertTrue(matchesSmsNumber("+15555550167", "+1 (555) 555-0167", "US"))
        assertFalse(matchesSmsNumber("+15555550167", "+1 (555) 555-0168", "US"))
    }

    @Test
    fun `a local number is compared with the country of the phone`() {
        every { PhoneNumberUtils.areSamePhoneNumber("+15555550167", "(555) 555-0167", "US") } returns true

        assertTrue(matchesSmsNumber("+15555550167", "(555) 555-0167", "US"))
        assertFalse(matchesSmsNumber("+15555550167", "(555) 555-0167", "IT"))
    }

    @Test
    fun `an alphanumeric sender matches only exactly and never as a number`() {
        assertTrue(matchesSmsNumber("MyBank24", "MyBank24", "US"))
        assertFalse(matchesSmsNumber("MyBank24", "mybank24", "US"))
        assertFalse(matchesSmsNumber("MyBank24", "24", "US"))
        assertFalse(matchesSmsNumber("24", "MyBank24", "US"))

        verify(exactly = 0) { PhoneNumberUtils.normalizeNumber(any()) }
        verify(exactly = 0) { PhoneNumberUtils.areSamePhoneNumber(any(), any(), any()) }
    }

    @Test
    fun `a message without a number and a filter without digits match nothing`() {
        assertFalse(matchesSmsNumber(null, "+15555550167", "US"))
        assertFalse(matchesSmsNumber("", "()", "US"))
    }
}

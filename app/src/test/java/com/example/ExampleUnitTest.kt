package com.example

import com.example.data.prefs.SipPreferencesRepository
import com.example.sip.RtpAudioSession
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class ExampleUnitTest {
  @Test
  fun parseServerAndPort_handlesHostAndPort() {
    assertEquals("103.170.231.10" to 5060, SipPreferencesRepository.parseServerAndPort("103.170.231.10"))
    assertEquals("sip.example.com" to 5080, SipPreferencesRepository.parseServerAndPort("sip:sip.example.com:5080/"))
  }

  @Test
  fun g711Codec_roundTripAccuracy() {
    val sample: Short = 4200
    val ulaw = RtpAudioSession.linearToUlaw(sample)
    val decoded = RtpAudioSession.ulawToLinear(ulaw)
    assertTrue(abs(sample - decoded) < 300)
  }
}

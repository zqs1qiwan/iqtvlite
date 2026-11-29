package com.cjlhll.iptv

import androidx.media3.common.C
import androidx.media3.exoplayer.DefaultRenderersFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioOutputPolicyTest {

    @Test
    fun passthroughModeParseHandlesCaseAndDefaultsToAuto() {
        assertEquals(AudioPassthroughMode.AUTO, AudioPassthroughMode.parse(null))
        assertEquals(AudioPassthroughMode.AUTO, AudioPassthroughMode.parse("unknown"))
        assertEquals(AudioPassthroughMode.FORCE, AudioPassthroughMode.parse("FORCE"))
        assertEquals(AudioPassthroughMode.OFF, AudioPassthroughMode.parse(" off "))
    }

    @Test
    fun decoderModeParseHandlesCaseAndDefaultsToAuto() {
        assertEquals(AudioDecoderMode.AUTO, AudioDecoderMode.parse(null))
        assertEquals(AudioDecoderMode.AUTO, AudioDecoderMode.parse("invalid"))
        assertEquals(AudioDecoderMode.SOFTWARE, AudioDecoderMode.parse("SOFTWARE"))
        assertEquals(AudioDecoderMode.HARDWARE, AudioDecoderMode.parse("hardware"))
    }

    @Test
    fun forcePassthroughNeverPrefersFfmpegExtensionRenderer() {
        assertEquals(
            DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON,
            AudioOutputPolicy.resolveEffectiveAudioExtensionMode(
                decoderMode = AudioDecoderMode.SOFTWARE,
                passthroughMode = AudioPassthroughMode.FORCE,
            ),
        )
        assertEquals(
            DefaultRenderersFactory.EXTENSION_RENDERER_MODE_OFF,
            AudioOutputPolicy.resolveEffectiveAudioExtensionMode(
                decoderMode = AudioDecoderMode.HARDWARE,
                passthroughMode = AudioPassthroughMode.FORCE,
            ),
        )
    }

    @Test
    fun nonForcePassthroughRespectsDecoderPreference() {
        assertEquals(
            DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON,
            AudioOutputPolicy.resolveEffectiveAudioExtensionMode(AudioDecoderMode.AUTO, AudioPassthroughMode.AUTO),
        )
        assertEquals(
            DefaultRenderersFactory.EXTENSION_RENDERER_MODE_PREFER,
            AudioOutputPolicy.resolveEffectiveAudioExtensionMode(AudioDecoderMode.SOFTWARE, AudioPassthroughMode.AUTO),
        )
        assertEquals(
            DefaultRenderersFactory.EXTENSION_RENDERER_MODE_PREFER,
            AudioOutputPolicy.resolveEffectiveAudioExtensionMode(AudioDecoderMode.SOFTWARE, AudioPassthroughMode.OFF),
        )
        assertEquals(
            DefaultRenderersFactory.EXTENSION_RENDERER_MODE_OFF,
            AudioOutputPolicy.resolveEffectiveAudioExtensionMode(AudioDecoderMode.HARDWARE, AudioPassthroughMode.OFF),
        )
    }

    @Test
    fun forcedPassthroughEncodingsExpandAcrossSdkLevels() {
        val api19 = AudioOutputPolicy.forcedPassthroughEncodings(19).toSet()
        assertTrue(C.ENCODING_PCM_16BIT in api19)
        assertTrue(C.ENCODING_AC3 in api19)
        assertTrue(C.ENCODING_E_AC3 in api19)
        assertFalse(C.ENCODING_DTS in api19)

        val api23 = AudioOutputPolicy.forcedPassthroughEncodings(23).toSet()
        assertTrue(C.ENCODING_DOLBY_TRUEHD in api23)
        assertTrue(C.ENCODING_DTS in api23)
        assertTrue(C.ENCODING_DTS_HD in api23)
        assertFalse(C.ENCODING_E_AC3_JOC in api23)

        val api29 = AudioOutputPolicy.forcedPassthroughEncodings(29).toSet()
        assertTrue(C.ENCODING_E_AC3_JOC in api29)
        assertTrue(C.ENCODING_AC4 in api29)
    }
}

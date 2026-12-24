package com.jarvis.mobile.voice.audio

import android.content.Context
import android.media.AudioManager
import android.media.MediaRecorder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.reset
import org.mockito.kotlin.times
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever

/**
 * Unit tests for AudioRouteManager state transitions and recording source resolution.
 * Injects mocked BluetoothAudioRouter via reflection so production audio code stays untouched.
 */
class AudioRouteManagerTest {

    private lateinit var mockContext: Context
    private lateinit var mockAudioManager: AudioManager
    private lateinit var mockRouter: BluetoothAudioRouter
    private lateinit var manager: AudioRouteManager

    @Before
    fun setUp() {
        mockContext = mock()
        mockAudioManager = mock()
        mockRouter = mock()

        whenever(mockContext.applicationContext).thenReturn(mockContext)
        whenever(mockContext.getSystemService(Context.AUDIO_SERVICE)).thenReturn(mockAudioManager)

        val ctor = AudioRouteManager::class.java.getDeclaredConstructor(Context::class.java)
        ctor.isAccessible = true
        manager = ctor.newInstance(mockContext)

        val routerField = AudioRouteManager::class.java.getDeclaredField("router")
        routerField.isAccessible = true
        routerField.set(manager, mockRouter)
    }

    @Test
    fun `applyForState transitions invoke expected router methods`() {
        assertEquals(AudioRouteState.STANDBY, manager.currentState())

        // STANDBY -> LISTENING_BT
        manager.applyForState(AudioRouteState.LISTENING_BT)
        assertEquals(AudioRouteState.LISTENING_BT, manager.currentState())
        verify(mockRouter, times(1)).routeForVoiceInput()

        // LISTENING_BT -> SPEAKING
        manager.applyForState(AudioRouteState.SPEAKING)
        assertEquals(AudioRouteState.SPEAKING, manager.currentState())
        verify(mockRouter, times(1)).restoreNormalRouting()

        // SPEAKING -> CALL
        manager.applyForState(AudioRouteState.CALL)
        assertEquals(AudioRouteState.CALL, manager.currentState())
        verify(mockRouter, times(1)).routeForCall()

        // CALL -> STANDBY
        manager.applyForState(AudioRouteState.STANDBY)
        assertEquals(AudioRouteState.STANDBY, manager.currentState())
        verify(mockRouter, times(2)).restoreNormalRouting()

        // Duplicate state is a no-op
        reset(mockRouter)
        manager.applyForState(AudioRouteState.STANDBY)
        verify(mockRouter, never()).restoreNormalRouting()
        verify(mockRouter, never()).routeForVoiceInput()
        verify(mockRouter, never()).routeForCall()
    }

    @Test
    fun `getAudioSourceForRecording returns VOICE_COMMUNICATION only when LISTENING_BT and SCO active`() {
        // STANDBY with SCO inactive -> VOICE_RECOGNITION
        whenever(mockRouter.isScoActuallyActive()).thenReturn(false)
        assertEquals(MediaRecorder.AudioSource.VOICE_RECOGNITION, manager.getAudioSourceForRecording())

        // LISTENING_BT with SCO active -> VOICE_COMMUNICATION
        manager.applyForState(AudioRouteState.LISTENING_BT)
        whenever(mockRouter.isScoActuallyActive()).thenReturn(true)
        assertEquals(MediaRecorder.AudioSource.VOICE_COMMUNICATION, manager.getAudioSourceForRecording())

        // LISTENING_BT with SCO inactive (timeout/fallback) -> VOICE_RECOGNITION
        whenever(mockRouter.isScoActuallyActive()).thenReturn(false)
        assertEquals(MediaRecorder.AudioSource.VOICE_RECOGNITION, manager.getAudioSourceForRecording())

        // LISTENING_PHONE even if SCO flag stale true -> VOICE_RECOGNITION
        manager.applyForState(AudioRouteState.LISTENING_PHONE)
        whenever(mockRouter.isScoActuallyActive()).thenReturn(true)
        assertEquals(MediaRecorder.AudioSource.VOICE_RECOGNITION, manager.getAudioSourceForRecording())
    }

    @Test
    fun `resolveListeningState respects headset connection`() {
        whenever(mockRouter.isHeadsetConnected()).thenReturn(true)
        assertEquals(AudioRouteState.LISTENING_BT, manager.resolveListeningState())

        whenever(mockRouter.isHeadsetConnected()).thenReturn(false)
        assertEquals(AudioRouteState.LISTENING_PHONE, manager.resolveListeningState())
    }

    @Test
    fun `isScoActive delegates to router and handles false when communicationDevice null`() {
        whenever(mockAudioManager.communicationDevice).thenReturn(null)
        whenever(mockRouter.isScoActuallyActive()).thenReturn(false)
        assertFalse(manager.isScoActive())

        whenever(mockRouter.isScoActuallyActive()).thenReturn(true)
        assertTrue(manager.isScoActive())
    }
}

/*
 * Copyright (C) 2026 Halcyon Project
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package org.hlcyn.xiaomiparts.features.clearspeaker

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.hlcyn.xiaomiparts.R

data class ClearSpeakerState(
    val isPlaying: Boolean = false,
    val remainingSeconds: Int = 0,
)

class ClearSpeakerController private constructor(private val appContext: Context) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var mediaPlayer: MediaPlayer? = null
    private var timerJob: Job? = null

    private val _state = MutableStateFlow(ClearSpeakerState())
    val state: StateFlow<ClearSpeakerState> = _state.asStateFlow()

    fun start(): Boolean {
        if (_state.value.isPlaying) return true
        val player = MediaPlayer().apply {
            setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
            )
            isLooping = true
        }
        try {
            appContext.resources.openRawResourceFd(R.raw.clear_speaker_sound).use { afd ->
                player.setDataSource(afd)
            }
            player.setVolume(1.0f, 1.0f)
            player.prepare()
            player.start()
        } catch (e: Exception) {
            Log.e(TAG, "Failed to start speaker sweep: ${e.message}")
            runCatching { player.release() }
            return false
        }

        mediaPlayer = player
        _state.value = ClearSpeakerState(isPlaying = true, remainingSeconds = DURATION_SECONDS)
        timerJob?.cancel()
        timerJob = scope.launch {
            for (remaining in DURATION_SECONDS downTo 1) {
                _state.value = ClearSpeakerState(isPlaying = true, remainingSeconds = remaining)
                delay(1_000L)
            }
            stop()
        }
        return true
    }

    fun stop() {
        timerJob?.cancel()
        timerJob = null
        mediaPlayer?.let { player ->
            runCatching {
                if (player.isPlaying) player.stop()
                player.reset()
            }
            runCatching { player.release() }
        }
        mediaPlayer = null
        _state.value = ClearSpeakerState(isPlaying = false, remainingSeconds = 0)
    }

    companion object {
        private const val TAG = "ClearSpeakerController"
        const val DURATION_SECONDS = 30

        @Volatile
        private var instance: ClearSpeakerController? = null

        fun get(context: Context): ClearSpeakerController =
            instance ?: synchronized(this) {
                instance ?: ClearSpeakerController(context.applicationContext).also { instance = it }
            }
    }
}

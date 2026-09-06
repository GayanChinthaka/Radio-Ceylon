package com.pokerlanka.radio_ceylon.service

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

object SleepTimerManager {

    private val scope = CoroutineScope(Dispatchers.Main)
    private var timerJob: Job? = null

    private val _remainingSeconds = MutableStateFlow<Long?>(null)
    val remainingSeconds: StateFlow<Long?> = _remainingSeconds.asStateFlow()

    fun startTimer(minutes: Int, onElapsed: () -> Unit) {
        cancelTimer()
        if (minutes <= 0) return

        var secondsLeft = minutes * 60L
        _remainingSeconds.value = secondsLeft

        timerJob = scope.launch {
            while (isActive && secondsLeft > 0) {
                delay(1000)
                secondsLeft -= 1
                _remainingSeconds.value = secondsLeft
            }
            _remainingSeconds.value = null
            onElapsed()
        }
    }

    fun cancelTimer() {
        timerJob?.cancel()
        timerJob = null
        _remainingSeconds.value = null
    }
}

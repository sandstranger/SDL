@file:JvmName("Input")

package org.libsdl3.app

import android.os.Build
import android.os.Looper
import android.view.KeyEvent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val ESCAPE_KEYCODE = 4
const val INPUT_DELAY_MILLIS : Long = 50

// Everything below runs on the UI thread, where SDL sends its own key events: the coroutines are on Dispatchers.Main
// and a call from another thread is moved there. keyPresses is touched from there only.
private val inputCoroutineScope = CoroutineScope(Dispatchers.Main + SupervisorJob())

// The key presses not done yet (a delay before the press or the release), by key
private class KeyPress {
    var job: Job? = null
    var held = false    // pressed, not released yet
}
private val keyPresses = HashMap<Int, KeyPress>()

fun onKeyDown(keyCode: Int,startDelayMS : Long = 0, delayBeforeKeyRelease : Long = 0,
              repeatCount : Int = 1) {
    if (Looper.myLooper() != Looper.getMainLooper()) {
        inputCoroutineScope.launch { onKeyDown(keyCode, startDelayMS, delayBeforeKeyRelease, repeatCount) }
        return
    }
    if (startDelayMS == 0L && delayBeforeKeyRelease == 0L){
        // (repeatCount was ignored here)
        releaseKeyPress(keyCode)
        for (i in 0 until repeatCount) {
            onKeyDown(keyCode)
        }
    }
    else{
        startKeyPress(keyCode, startDelayMS, delayBeforeKeyRelease, repeatCount)
    }
}

internal fun onEscapeBtnClicked (keyCode : Int, event : KeyEvent) {
    // only the first down of a press: holding the back button sent an Escape for each of its auto repeats
    if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0 && keyCode == ESCAPE_KEYCODE &&
        Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
        onKeyDown(KeyEvent.KEYCODE_ESCAPE, delayBeforeKeyRelease = INPUT_DELAY_MILLIS)
    }
}

suspend fun onKeyDownTask(keyCode: Int,startDelayMS : Long = 0L, delayBeforeKeyRelease : Long = 0L,
                                  repeatCount : Int = 1){
    var held = false
    try {
        for (i in 0 until repeatCount) {
            if (startDelayMS > 0) {
                delay(startDelayMS)
            }
            sendKeyDown(keyCode)
            held = true
            if (delayBeforeKeyRelease > 0) {
                delay(delayBeforeKeyRelease)
            }
            held = false
            sendKeyUp(keyCode)
        }
    } finally {
        // cancelled between the press and the release: the key was left held down
        if (held) {
            sendKeyUp(keyCode)
        }
    }
}

// A press of a key whose previous one is not done yet (its release still waits: the same letter typed twice within
// the delay, back pressed twice) came while the key was still down - SDL took it for an auto repeat, which games
// ignore: it was lost. The previous press is finished first (released now), then this one starts.
private fun startKeyPress(keyCode: Int, startDelayMS: Long, delayBeforeKeyRelease: Long, repeatCount: Int) {
    releaseKeyPress(keyCode)
    val press = KeyPress()
    keyPresses[keyCode] = press
    press.job = inputCoroutineScope.launch {
        try {
            for (i in 0 until repeatCount) {
                if (startDelayMS > 0) {
                    delay(startDelayMS)
                }
                sendKeyDown(keyCode)
                press.held = true
                if (delayBeforeKeyRelease > 0) {
                    delay(delayBeforeKeyRelease)
                }
                press.held = false
                sendKeyUp(keyCode)
            }
        } finally {
            // cancelled between the press and the release: the key is not left held down
            if (press.held) {
                press.held = false
                sendKeyUp(keyCode)
            }
            if (keyPresses[keyCode] === press) {
                keyPresses.remove(keyCode)
            }
        }
    }
}

// The press of this key not done yet, if any: cancelled, its key released now if it was down
private fun releaseKeyPress(keyCode: Int) {
    val previous = keyPresses.remove(keyCode) ?: return
    previous.job?.cancel()
    if (previous.held) {
        previous.held = false
        sendKeyUp(keyCode)
    }
}

private fun onKeyDown (keyCode: Int){
    sendKeyDown(keyCode)
    sendKeyUp(keyCode)
}

// Not when SDL's libraries failed to load (its error dialog is up): the native methods are not there, and the
// UnsatisfiedLinkError - an Error, which the SupervisorJob does not stop - crashed the app on a back press.
private fun sendKeyDown(keyCode: Int) {
    if (!SDLActivity.mBrokenLibraries) {
        SDLActivity.onNativeKeyDown(keyCode)
    }
}

private fun sendKeyUp(keyCode: Int) {
    if (!SDLActivity.mBrokenLibraries) {
        SDLActivity.onNativeKeyUp(keyCode)
    }
}

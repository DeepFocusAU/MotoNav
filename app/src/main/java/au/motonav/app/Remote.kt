package au.motonav.app

import android.content.Context
import android.view.KeyEvent
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow

/** The five controls on a handlebar Bluetooth remote. The wheel reports up/down as two keys. */
enum class RemoteInput { SCROLL_UP, SCROLL_DOWN, PUSH, BACK, NEXT }

/** MotoDash forwards a remote press here when, in the mini-split, its strip overlay held key focus. */
const val REMOTE_ACTION = "au.motonav.app.action.REMOTE"
const val REMOTE_EXTRA_INPUT = "au.motonav.app.extra.REMOTE_INPUT"

/**
 * Maps a handlebar remote's key codes to the five controls. These remotes present to Android as a
 * Bluetooth keyboard/media device, and the exact codes vary by model and mode, so the codes are
 * learned on the phone (Settings > Handlebar remote > Set up buttons). The defaults are the usual
 * ones (wheel = volume keys, buttons = media prev/next, push = play/pause) as a starting point.
 */
object RemoteConfig {
    private const val PREFS = "motonav"
    const val KEY_ENABLED = "remote_on"

    val defaults = mapOf(
        RemoteInput.SCROLL_UP to KeyEvent.KEYCODE_VOLUME_UP,
        RemoteInput.SCROLL_DOWN to KeyEvent.KEYCODE_VOLUME_DOWN,
        RemoteInput.PUSH to KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
        RemoteInput.BACK to KeyEvent.KEYCODE_MEDIA_PREVIOUS,
        RemoteInput.NEXT to KeyEvent.KEYCODE_MEDIA_NEXT,
    )

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun enabled(ctx: Context) = prefs(ctx).getBoolean(KEY_ENABLED, false)
    fun setEnabled(ctx: Context, on: Boolean) = prefs(ctx).edit().putBoolean(KEY_ENABLED, on).apply()

    fun code(ctx: Context, input: RemoteInput): Int =
        prefs(ctx).getInt("remote_code_${input.name}", defaults.getValue(input))

    fun setCode(ctx: Context, input: RemoteInput, code: Int) =
        prefs(ctx).edit().putInt("remote_code_${input.name}", code).apply()

    fun resetCodes(ctx: Context) {
        val e = prefs(ctx).edit()
        RemoteInput.entries.forEach { e.remove("remote_code_${it.name}") }
        e.apply()
    }

    /** The control assigned to [code], or null. KEYCODE_BACK is never matched, so system Back still works. */
    fun inputFor(ctx: Context, code: Int): RemoteInput? {
        if (code == KeyEvent.KEYCODE_BACK) return null
        return RemoteInput.entries.firstOrNull { code(ctx, it) == code }
    }
}

/** Carries remote presses from the Activity's key handler to the map, and raw codes while learning. */
object RemoteBus {
    val events = MutableSharedFlow<RemoteInput>(extraBufferCapacity = 32, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    /** Raw key codes delivered here (not matched) while a learn step is running. */
    val learnCode = MutableSharedFlow<Int>(extraBufferCapacity = 8, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    /** True while the Settings "Set up buttons" flow is capturing: the Activity swallows keys and reports codes. */
    @Volatile
    var learning = false
}

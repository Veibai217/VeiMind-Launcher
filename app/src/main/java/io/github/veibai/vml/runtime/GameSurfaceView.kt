package io.github.veibai.vml.runtime

import android.annotation.SuppressLint
import android.graphics.PixelFormat
import android.text.InputType
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import io.github.veibai.vml.core.util.SdlKeycodes

/**
 * SurfaceView bridging Android touch/mouse/keyboard/IME into SDL events over our IPC socket.
 *
 * Touch mapping (documented in HUD help):
 * - One-finger tap / drag    -> left mouse button down / motion / up
 * - Two-finger quick tap     -> right mouse click (and cleanly releases left button first)
 * - Two-finger vertical drag -> mouse wheel scroll
 * - Physical mouse           -> left/right/middle buttons + wheel + hover motion
 * - Hardware & soft keyboard -> SDL scancode key events + UTF-8 SDL_TEXTINPUT commits
 */
@SuppressLint("ClickableViewAccessibility")
class GameSurfaceView(
    private val activity: GameActivity,
    private val session: GameSession
) : SurfaceView(activity) {

    init {
        holder.setFormat(PixelFormat.RGBA_8888)
        isFocusable = true
        isFocusableInTouchMode = true
        isClickable = true

        holder.addCallback(object : SurfaceHolder.Callback {
            override fun surfaceCreated(holder: SurfaceHolder) {
                session.onSurfaceAvailable(holder.surface, holder.surfaceFrame.width(), holder.surfaceFrame.height())
            }

            override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
                session.onSurfaceAvailable(holder.surface, width, height)
            }

            override fun surfaceDestroyed(holder: SurfaceHolder) {
                session.onSurfaceAvailable(null, width, height)
            }
        })
    }

    private fun scaleX(x: Float): Int =
        (x * (session.surfacePixelWidth.toFloat() / width.coerceAtLeast(1))).toInt()

    private fun scaleY(y: Float): Int =
        (y * (session.surfacePixelHeight.toFloat() / height.coerceAtLeast(1))).toInt()

    private fun send(type: Int, a: Int = 0, b: Int = 0, c: Int = 0, d: Int = 0, text: String? = null) {
        runCatching { NativeVmBridge.nativeSendInput(type, a, b, c, d, text) }
    }

    private var fingerDown = false
    private var twoFingerStartTime = 0L
    private var twoFingerStartMidX = 0f
    private var twoFingerStartMidY = 0f
    private var twoFingerLastMidX = 0f
    private var twoFingerLastMidY = 0f
    private var twoFingerMoved = false
    private var scrollAccumX = 0f
    private var scrollAccumY = 0f

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (isPhysicalMouse(event)) return handleMouseEvent(event)

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                fingerDown = true
                requestFocus()
                send(NativeVmBridge.MSG_TOUCH_DOWN, scaleX(event.x), scaleY(event.y), NativeVmBridge.SDL_BUTTON_LEFT)
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                if (event.pointerCount == 2) {
                    twoFingerStartTime = System.currentTimeMillis()
                    twoFingerStartMidX = (event.getX(0) + event.getX(1)) * 0.5f
                    twoFingerStartMidY = (event.getY(0) + event.getY(1)) * 0.5f
                    twoFingerLastMidX = twoFingerStartMidX
                    twoFingerLastMidY = twoFingerStartMidY
                    twoFingerMoved = false
                    scrollAccumX = 0f
                    scrollAccumY = 0f
                }
            }
            MotionEvent.ACTION_MOVE -> {
                if (event.pointerCount >= 2) {
                    val midX = (event.getX(0) + event.getX(1)) * 0.5f
                    val midY = (event.getY(0) + event.getY(1)) * 0.5f
                    val totalDx = midX - twoFingerStartMidX
                    val totalDy = midY - twoFingerStartMidY
                    if (Math.abs(totalDy) > 26f || Math.abs(totalDx) > 26f) {
                        twoFingerMoved = true
                    }
                    if (twoFingerMoved) {
                        scrollAccumX += (midX - twoFingerLastMidX)
                        scrollAccumY += (midY - twoFingerLastMidY)
                        if (Math.abs(scrollAccumY) >= 36f) {
                            val ticks = (scrollAccumY / 36f).toInt().coerceIn(-6, 6)
                            if (ticks != 0) {
                                send(NativeVmBridge.MSG_MOUSE_WHEEL, 0, ticks)
                                scrollAccumY -= ticks * 36f
                            }
                        }
                        if (Math.abs(scrollAccumX) >= 36f) {
                            val ticks = (scrollAccumX / 36f).toInt().coerceIn(-6, 6)
                            if (ticks != 0) {
                                send(NativeVmBridge.MSG_MOUSE_WHEEL, ticks, 0)
                                scrollAccumX -= ticks * 36f
                            }
                        }
                    }
                    twoFingerLastMidX = midX
                    twoFingerLastMidY = midY
                } else if (fingerDown) {
                    send(NativeVmBridge.MSG_TOUCH_MOVE, scaleX(event.x), scaleY(event.y))
                }
            }
            MotionEvent.ACTION_POINTER_UP -> {
                if (event.pointerCount == 2 && twoFingerStartTime > 0L) {
                    val elapsed = System.currentTimeMillis() - twoFingerStartTime
                    val midX = (event.getX(0) + event.getX(1)) * 0.5f
                    val midY = (event.getY(0) + event.getY(1)) * 0.5f
                    if (!twoFingerMoved && elapsed < 320L) {
                        // Release any held left click first to avoid stuck modifier/drag state
                        if (fingerDown) {
                            send(NativeVmBridge.MSG_TOUCH_UP, scaleX(midX), scaleY(midY), NativeVmBridge.SDL_BUTTON_LEFT)
                            fingerDown = false
                        }
                        send(NativeVmBridge.MSG_TOUCH_DOWN, scaleX(midX), scaleY(midY), NativeVmBridge.SDL_BUTTON_RIGHT)
                        send(NativeVmBridge.MSG_TOUCH_UP, scaleX(midX), scaleY(midY), NativeVmBridge.SDL_BUTTON_RIGHT)
                    }
                    twoFingerStartTime = 0L
                }
            }
            MotionEvent.ACTION_UP -> {
                if (fingerDown) {
                    send(NativeVmBridge.MSG_TOUCH_UP, scaleX(event.x), scaleY(event.y), NativeVmBridge.SDL_BUTTON_LEFT)
                    fingerDown = false
                }
            }
            MotionEvent.ACTION_CANCEL -> {
                if (fingerDown) {
                    send(NativeVmBridge.MSG_TOUCH_UP, scaleX(event.x), scaleY(event.y), NativeVmBridge.SDL_BUTTON_LEFT)
                    fingerDown = false
                }
            }
        }
        return true
    }

    private fun isPhysicalMouse(event: MotionEvent): Boolean =
        event.getToolType(0) == MotionEvent.TOOL_TYPE_MOUSE ||
            (event.source and InputDevice.SOURCE_MOUSE) == InputDevice.SOURCE_MOUSE

    private fun sdlButtonFromAndroid(actionButton: Int): Int = when (actionButton) {
        MotionEvent.BUTTON_PRIMARY -> NativeVmBridge.SDL_BUTTON_LEFT
        MotionEvent.BUTTON_SECONDARY -> NativeVmBridge.SDL_BUTTON_RIGHT
        MotionEvent.BUTTON_TERTIARY -> NativeVmBridge.SDL_BUTTON_MIDDLE
        MotionEvent.BUTTON_BACK -> 4
        MotionEvent.BUTTON_FORWARD -> 5
        else -> NativeVmBridge.SDL_BUTTON_LEFT
    }

    private fun handleMouseEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_HOVER_MOVE -> send(NativeVmBridge.MSG_MOUSE_MOVE, scaleX(event.x), scaleY(event.y))
            MotionEvent.ACTION_BUTTON_PRESS -> {
                send(NativeVmBridge.MSG_MOUSE_BUTTON, scaleX(event.x), scaleY(event.y), sdlButtonFromAndroid(event.actionButton), 1)
                return true
            }
            MotionEvent.ACTION_BUTTON_RELEASE -> {
                send(NativeVmBridge.MSG_MOUSE_BUTTON, scaleX(event.x), scaleY(event.y), sdlButtonFromAndroid(event.actionButton), 0)
                return true
            }
            MotionEvent.ACTION_SCROLL -> {
                val v = event.getAxisValue(MotionEvent.AXIS_VSCROLL)
                val h = event.getAxisValue(MotionEvent.AXIS_HSCROLL)
                send(NativeVmBridge.MSG_MOUSE_WHEEL, (h * 3f).toInt(), (v * 3f).toInt())
                return true
            }
        }
        return true
    }

    override fun onGenericMotionEvent(event: MotionEvent): Boolean {
        if (isPhysicalMouse(event)) return handleMouseEvent(event)
        return super.onGenericMotionEvent(event)
    }

    override fun onCreateInputConnection(outAttrs: EditorInfo): InputConnection {
        outAttrs.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_NORMAL
        outAttrs.imeOptions = EditorInfo.IME_FLAG_NO_FULLSCREEN or EditorInfo.IME_FLAG_NO_EXTRACT_UI or EditorInfo.IME_ACTION_NONE
        return object : BaseInputConnection(this, true) {
            override fun commitText(text: CharSequence?, newCursorPosition: Int): Boolean {
                if (!text.isNullOrEmpty()) send(NativeVmBridge.MSG_TEXT, text = text.toString())
                return true
            }

            override fun deleteSurroundingText(beforeLength: Int, afterLength: Int): Boolean {
                val times = beforeLength.coerceIn(1, 24)
                repeat(times) {
                    send(NativeVmBridge.MSG_KEY, 42, 1, 0)
                    send(NativeVmBridge.MSG_KEY, 42, 0, 0)
                }
                return true
            }

            override fun sendKeyEvent(event: KeyEvent): Boolean {
                return activity.handleHardwareKey(event.keyCode, event.action, event)
            }

            override fun finishComposingText(): Boolean = true

            override fun setComposingText(text: CharSequence?, newCursorPosition: Int): Boolean {
                // Do not forward composing previews: commitText will deliver the final string once.
                return true
            }
        }
    }

    override fun onKeyPreIme(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode == KeyEvent.KEYCODE_BACK) {
            // Route BACK to game Escape rather than finishing activity unexpectedly
            return activity.handleHardwareKey(keyCode, event.action, event)
        }
        return super.onKeyPreIme(keyCode, event)
    }
}

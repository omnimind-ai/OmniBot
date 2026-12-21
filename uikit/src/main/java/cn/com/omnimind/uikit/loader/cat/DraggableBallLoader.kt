package cn.com.omnimind.uikit.loader.cat

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.content.res.Configuration
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.view.Gravity
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import cn.com.omnimind.baselib.util.OmniLog
import cn.com.omnimind.uikit.R
import com.bumptech.glide.Glide
import java.io.File
import kotlin.math.abs
import kotlin.math.max

class DraggableBallLoader(
    private val context: Context
) {
    companion object {
        private const val TAG = "PetOverlay"
        private const val BUILTIN_PET_SIZE_DP = 80
        private const val CUSTOM_PET_SIZE_DP = 72
        private const val HINT_WIDTH_DP = 280
        private const val HINT_GAP_DP = 8
    }

    private val windowManager =
        context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val overlayWindowType =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }
    private var currentPetSizePx = dp(BUILTIN_PET_SIZE_DP)
    private val hintMaxWidthPx = dp(
        HINT_WIDTH_DP - BUILTIN_PET_SIZE_DP - HINT_GAP_DP
    )
    private val hintGapPx = dp(HINT_GAP_DP)
    private val imageView = PetSpriteView(context).apply {
        setAnimationActive(false)
        scaleType = ImageView.ScaleType.FIT_CENTER
        setImageResource(R.drawable.pet_default)
    }
    private var builtin: BuiltinPetPlayer? = null
    private var baseAction = PetAnimationAction.IDLE
    private val messageView = TextView(context).apply {
        setTextColor(Color.WHITE)
        background = GradientDrawable().apply {
            setColor(0xE6222633.toInt())
            cornerRadius = dp(16).toFloat()
        }
        setPadding(dp(12), dp(8), dp(12), dp(8))
        textSize = 14f
        typeface = Typeface.DEFAULT_BOLD
        visibility = View.GONE
    }
    private val container = object : FrameLayout(context) {
        override fun onConfigurationChanged(newConfig: Configuration) {
            super.onConfigurationChanged(newConfig)
            if (isAttachedToWindow) {
                cancelGesture()
                moveTo(params.x, params.y)
            }
        }
    }.apply {
        addView(
            imageView,
            FrameLayout.LayoutParams(
                currentPetSizePx,
                currentPetSizePx,
                Gravity.END or Gravity.CENTER_VERTICAL
            )
        )
    }
    private val params = WindowManager.LayoutParams(
        currentPetSizePx,
        currentPetSizePx,
        overlayWindowType,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
        PixelFormat.TRANSLUCENT
    ).apply {
        gravity = Gravity.TOP or Gravity.LEFT
        x = context.resources.displayMetrics.widthPixels - width
        y = context.resources.displayMetrics.heightPixels / 2
    }
    private val messageParams = WindowManager.LayoutParams(
        WindowManager.LayoutParams.WRAP_CONTENT,
        WindowManager.LayoutParams.WRAP_CONTENT,
        overlayWindowType,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
        PixelFormat.TRANSLUCENT
    ).apply {
        gravity = Gravity.TOP or Gravity.LEFT
    }

    var isAttachedToWindow: Boolean = false
        private set
    private var isMessageAttachedToWindow = false
    private var hiddenForExternalActivity = false
    private var messageHiddenForExternalActivity = false
    private var completionAction: (() -> Unit)? = null
    private var downX = 0f
    private var downY = 0f
    private var startX = 0
    private var startY = 0

    private var velocity: VelocityTracker? = null
    private var fling: ValueAnimator? = null
    private var dragging = false
    private var longPressed = false
    private val longPress = Runnable { longPressed = imageView.performLongClick() }

    init {
        refreshPetAppearance()
        imageView.setOnClickListener {
            val action = completionAction
            if (action != null) {
                collapseNotChangeState()
                action()
            } else {
                builtin?.tap() ?: play(PetAnimationAction.WAVING, loop = false)
            }
        }
        imageView.setOnLongClickListener {
            val player = builtin ?: return@setOnLongClickListener false
            if (completionAction != null) return@setOnLongClickListener false
            player.toggleSleep()
            true
        }
        installDragHandler()
    }

    fun loadBall() {
        if (isAttachedToWindow) return
        collapseNotChangeState()
        runCatching {
            windowManager.addView(container, params)
            isAttachedToWindow = true
            hiddenForExternalActivity = false
            setActive(true, greet = true)
        }.onFailure { OmniLog.e(TAG, "Unable to show pet overlay", it) }
    }

    fun collapseNotChangeState() {
        completionAction = null
        hideMessage()
        play(baseAction)
    }

    fun collapse() = collapseNotChangeState()

    fun message(message: String, onClick: (() -> Unit)? = null): Boolean {
        if (!isAttachedToWindow) return false
        messageView.text = message
        messageView.visibility = View.VISIBLE
        completionAction = onClick
        if (onClick == null) {
            play(PetAnimationAction.WAITING)
        } else {
            play(PetAnimationAction.JUMPING, loop = false)
        }
        return showOrUpdateMessage()
    }

    fun refreshPetAppearance() {
        val prefs = context.getSharedPreferences("OmnibotSettings", Context.MODE_PRIVATE)
        val selection = PetSelection.resolve(
            prefs.getString(PetSelection.ID_KEY, null),
            prefs.getString(PetSelection.PATH_KEY, null)
        )
        cancelGesture()
        builtin?.release()
        builtin = null
        Glide.with(imageView).clear(imageView)
        imageView.clearSpriteAtlas()
        if (selection == PetSelection.DEFAULT) {
            updatePetSize(BUILTIN_PET_SIZE_DP)
            imageView.setImageResource(R.drawable.pet_default)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                builtin = BuiltinPetPlayer(imageView).also {
                    it.action(baseAction, true, baseAction)
                    it.setActive(isAttachedToWindow)
                }
            }
            return
        }
        val file = File(selection.path)
        updatePetSize(CUSTOM_PET_SIZE_DP)
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        val spec = PetSpriteAtlasSpec.detect(bounds.outWidth, bounds.outHeight)
        if (spec != null) {
            val bitmap = BitmapFactory.decodeFile(file.absolutePath)
            if (bitmap != null && imageView.setSpriteAtlas(bitmap, spec)) {
                play(baseAction)
                return
            }
            bitmap?.takeUnless { it.isRecycled }?.recycle()
        }
        Glide.with(imageView).load(file).error(R.drawable.pet_default).fitCenter().into(imageView)
    }

    private fun setActive(active: Boolean, greet: Boolean = false) {
        imageView.setAnimationActive(active)
        builtin?.setActive(active, greet)
        if (greet && builtin == null) play(PetAnimationAction.WAVING, loop = false)
        if (!active) cancelGesture()
    }

    private fun play(action: PetAnimationAction, loop: Boolean = true): Boolean {
        val player = builtin
        if (player != null) {
            player.action(action, loop, baseAction)
            return true
        }
        return imageView.play(action, loop, fallback = if (loop) null else baseAction)
    }

    fun playPetAction(action: String, loop: Boolean = true): Boolean {
        val resolved = PetAnimationAction.fromWireName(action) ?: return false
        baseAction = if (loop) resolved else PetAnimationAction.IDLE
        return play(resolved, loop)
    }

    fun destroy() {
        completionAction = null
        hideMessage()
        setActive(false)
        builtin?.release()
        builtin = null
        Glide.with(imageView).clear(imageView)
        if (isAttachedToWindow) {
            runCatching { windowManager.removeView(container) }
        }
        isAttachedToWindow = false
        hiddenForExternalActivity = false
        messageHiddenForExternalActivity = false
        imageView.release()
    }

    fun hideForExternalActivity(): Boolean {
        if (!isAttachedToWindow) return false
        messageHiddenForExternalActivity = isMessageAttachedToWindow
        if (isMessageAttachedToWindow) {
            runCatching { windowManager.removeView(messageView) }
            isMessageAttachedToWindow = false
        }
        return runCatching {
            windowManager.removeView(container)
            isAttachedToWindow = false
            hiddenForExternalActivity = true
            setActive(false)
            true
        }.getOrElse {
            OmniLog.e(TAG, "Unable to hide pet overlay", it)
            false
        }
    }

    fun restoreAfterExternalActivity(): Boolean {
        if (!hiddenForExternalActivity || isAttachedToWindow) return false
        return runCatching {
            windowManager.addView(container, params)
            isAttachedToWindow = true
            hiddenForExternalActivity = false
            setActive(true)
            if (messageHiddenForExternalActivity) {
                messageHiddenForExternalActivity = false
                showOrUpdateMessage()
            }
            true
        }.getOrElse {
            OmniLog.e(TAG, "Unable to restore pet overlay", it)
            false
        }
    }

    private fun moveTo(x: Int, y: Int) {
        val screen = context.resources.displayMetrics
        params.x = x.coerceIn(0, (screen.widthPixels - currentPetSizePx).coerceAtLeast(0))
        params.y = y.coerceIn(0, (screen.heightPixels - currentPetSizePx).coerceAtLeast(0))
        if (isAttachedToWindow) {
            runCatching { windowManager.updateViewLayout(container, params) }
        }
        if (isMessageAttachedToWindow) {
            positionMessageWindow()
            runCatching { windowManager.updateViewLayout(messageView, messageParams) }
        }
    }

    private fun showOrUpdateMessage(): Boolean {
        if (!isAttachedToWindow) return false
        positionMessageWindow()
        return runCatching {
            if (isMessageAttachedToWindow) {
                windowManager.updateViewLayout(messageView, messageParams)
            } else {
                windowManager.addView(messageView, messageParams)
                isMessageAttachedToWindow = true
            }
            true
        }.getOrElse {
            OmniLog.e(TAG, "Unable to show pet message", it)
            false
        }
    }

    private fun positionMessageWindow() {
        val screen = context.resources.displayMetrics
        val available = max(params.x, screen.widthPixels - params.x - currentPetSizePx)
        val maxWidth = (available - hintGapPx).coerceIn(1, hintMaxWidthPx)
        messageView.measure(
            View.MeasureSpec.makeMeasureSpec(maxWidth, View.MeasureSpec.AT_MOST),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        )
        val measuredWidth = messageView.measuredWidth.coerceAtMost(maxWidth)
        val measuredHeight = messageView.measuredHeight
        messageParams.width = measuredWidth
        messageParams.height = measuredHeight
        messageParams.x = PetPosition.messageX(
            params.x, currentPetSizePx, hintGapPx, measuredWidth, screen.widthPixels
        )
        messageParams.y = (params.y + (currentPetSizePx - measuredHeight) / 2)
            .coerceIn(0, (screen.heightPixels - measuredHeight).coerceAtLeast(0))
    }

    private fun updatePetSize(sizeDp: Int) {
        val targetSizePx = dp(sizeDp)
        if (targetSizePx == currentPetSizePx) return

        val previousSizePx = currentPetSizePx
        currentPetSizePx = targetSizePx
        val sizeDelta = targetSizePx - previousSizePx
        val displayMetrics = context.resources.displayMetrics

        params.width = targetSizePx
        params.height = targetSizePx
        params.x = (params.x - sizeDelta / 2)
            .coerceIn(0, (displayMetrics.widthPixels - targetSizePx).coerceAtLeast(0))
        params.y = (params.y - sizeDelta / 2)
            .coerceIn(0, (displayMetrics.heightPixels - targetSizePx).coerceAtLeast(0))

        imageView.layoutParams = FrameLayout.LayoutParams(
            targetSizePx,
            targetSizePx,
            Gravity.END or Gravity.CENTER_VERTICAL
        )
        if (isAttachedToWindow) {
            runCatching { windowManager.updateViewLayout(container, params) }
        }
        if (isMessageAttachedToWindow) {
            positionMessageWindow()
            runCatching { windowManager.updateViewLayout(messageView, messageParams) }
        }
    }

    private fun hideMessage() {
        messageView.visibility = View.GONE
        if (isMessageAttachedToWindow) {
            runCatching { windowManager.removeView(messageView) }
            isMessageAttachedToWindow = false
        }
        messageHiddenForExternalActivity = false
    }

    private fun cancelGesture() {
        imageView.removeCallbacks(longPress)
        imageView.animate().cancel()
        imageView.scaleY = 1f
        velocity?.recycle()
        velocity = null
        fling?.removeAllListeners()
        fling?.cancel()
        fling = null
        if (dragging) endDrag()
    }

    private fun endDrag(impact: Boolean = false) {
        dragging = false
        builtin?.drag(false, impact) ?: play(baseAction)
    }

    private fun releaseDrag(vx: Float, vy: Float) {
        if (builtin == null || max(abs(vx), abs(vy)) < dp(550) ||
            !ValueAnimator.areAnimatorsEnabled()
        ) {
            endDrag()
            return
        }
        val x = params.x
        val y = params.y
        val screen = context.resources.displayMetrics
        val maxX = screen.widthPixels - currentPetSizePx
        val maxY = screen.heightPixels - currentPetSizePx
        var impact = false
        fling = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 420
            interpolator = android.view.animation.DecelerateInterpolator()
            addUpdateListener {
                val seconds = it.animatedFraction * 0.21f
                val nextX = x + vx * seconds
                val nextY = y + vy * seconds
                impact = nextX < 0 || nextX > maxX || nextY < 0 || nextY > maxY
                moveTo(PetPosition.rebound(nextX, maxX), PetPosition.rebound(nextY, maxY))
            }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    fling = null
                    endDrag(impact)
                }
            })
            start()
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun installDragHandler() {
        val slop = ViewConfiguration.get(context).scaledTouchSlop
        imageView.setOnTouchListener { _, event ->
            if (event.actionMasked == MotionEvent.ACTION_DOWN) {
                cancelGesture()
                longPressed = false
                downX = event.rawX
                downY = event.rawY
                startX = params.x
                startY = params.y
                if (builtin != null) {
                    velocity = VelocityTracker.obtain()
                    imageView.postDelayed(longPress, ViewConfiguration.getLongPressTimeout().toLong())
                    imageView.animate().scaleY(0.91f).setDuration(80).start()
                }
            }
            // The window itself moves with the finger, so velocity needs screen coordinates.
            velocity?.let { tracker ->
                val raw = MotionEvent.obtainNoHistory(event)
                raw.offsetLocation(event.rawX - event.x, event.rawY - event.y)
                tracker.addMovement(raw)
                raw.recycle()
            }
            when (event.actionMasked) {
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - downX
                    val dy = event.rawY - downY
                    if (!dragging && max(abs(dx), abs(dy)) > slop) {
                        dragging = true
                        imageView.removeCallbacks(longPress)
                        imageView.animate().scaleY(1f).setDuration(100).start()
                        builtin?.drag(true)
                    }
                    if (dragging) {
                        if (builtin == null) {
                            play(
                                if (dx > 0) PetAnimationAction.RUNNING_RIGHT
                                else PetAnimationAction.RUNNING_LEFT
                            )
                        }
                        moveTo(startX + dx.toInt(), startY + dy.toInt())
                    }
                }
                MotionEvent.ACTION_UP -> {
                    imageView.removeCallbacks(longPress)
                    if (builtin != null) imageView.animate().scaleY(1f).setDuration(140).start()
                    val tracker = velocity
                    velocity = null
                    if (dragging) {
                        tracker?.computeCurrentVelocity(1000, dp(2400).toFloat())
                        releaseDrag(tracker?.xVelocity ?: 0f, tracker?.yVelocity ?: 0f)
                    } else if (!longPressed) {
                        imageView.performClick()
                    }
                    tracker?.recycle()
                }
                MotionEvent.ACTION_CANCEL -> cancelGesture()
            }
            true
        }
    }

    private fun dp(value: Int): Int {
        return (value * context.resources.displayMetrics.density).toInt()
    }
}

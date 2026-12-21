package cn.com.omnimind.uikit.loader.cat

import android.animation.ValueAnimator
import android.graphics.ImageDecoder
import android.graphics.drawable.Animatable2
import android.graphics.drawable.AnimatedImageDrawable
import android.graphics.drawable.Drawable
import android.os.Build
import android.widget.ImageView
import androidx.annotation.RequiresApi
import cn.com.omnimind.baselib.util.OmniLog
import cn.com.omnimind.uikit.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@RequiresApi(Build.VERSION_CODES.P)
internal class BuiltinPetPlayer(private val view: ImageView) {
    private val scope = CoroutineScope(Dispatchers.Main.immediate)
    private val motion = BuiltinPetMotion()
    private var loading: Job? = null
    private var playing: AnimatedImageDrawable? = null
    private var active = false
    private var faceRight = false

    fun setActive(value: Boolean, greet: Boolean = false) {
        if (active == value) return
        active = value
        if (active) play(if (greet) PetClip.WAVE else motion.current) else stop()
    }

    fun action(action: PetAnimationAction, loop: Boolean, fallback: PetAnimationAction) {
        if (action == PetAnimationAction.RUNNING_LEFT || action == PetAnimationAction.RUNNING_RIGHT) {
            faceRight = action == PetAnimationAction.RUNNING_RIGHT
        }
        motion.action(PetClip.forAction(action), loop, PetClip.forAction(fallback))?.let(::play)
    }

    fun tap() = play(motion.tap())

    fun toggleSleep() = play(motion.toggleSleep())

    fun drag(active: Boolean, impact: Boolean = false) = play(motion.drag(active, impact))

    private fun play(clip: PetClip) {
        if (!active) return
        stop()
        if (!ValueAnimator.areAnimatorsEnabled()) {
            view.setImageResource(R.drawable.pet_default)
            return
        }
        // Retain the previous frame until decoding finishes. Cancelling the job
        // prevents a slow read from repainting a newer action or a custom pet.
        loading = scope.launch {
            val image = withContext(Dispatchers.IO) {
                try {
                    val source = ImageDecoder.createSource(view.context.assets, clip.path)
                    ImageDecoder.decodeDrawable(source) as? AnimatedImageDrawable
                } catch (error: Exception) {
                    OmniLog.w("PetOverlay", "Cannot decode $clip: ${error.message}")
                    null
                }
            }
            if (image == null) {
                view.setImageResource(R.drawable.pet_default)
                return@launch
            }
            playing = image
            view.scaleX = if (clip == PetClip.RUN && faceRight) -1f else 1f
            view.setImageDrawable(image)
            image.repeatCount = when {
                clip == PetClip.IDLE -> (2..5).random()
                clip == motion.current -> AnimatedImageDrawable.REPEAT_INFINITE
                else -> 0
            }
            if (image.repeatCount != AnimatedImageDrawable.REPEAT_INFINITE) {
                image.registerAnimationCallback(object : Animatable2.AnimationCallback() {
                    override fun onAnimationEnd(drawable: Drawable) {
                        if (playing === drawable) play(motion.after(clip))
                    }
                })
            }
            image.start()
        }
    }

    private fun stop() {
        loading?.cancel()
        loading = null
        val image = playing
        playing = null
        image?.clearAnimationCallbacks()
        image?.stop()
    }

    fun release() {
        stop()
        scope.cancel()
        view.scaleX = 1f
        view.setImageDrawable(null)
    }
}

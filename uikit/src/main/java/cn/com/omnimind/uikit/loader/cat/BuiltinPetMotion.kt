package cn.com.omnimind.uikit.loader.cat

/** Each WebP is a single action. Only the currently visible one is decoded. */
internal enum class PetClip {
    IDLE, WAVE, HAPPY, SHY, LAUGH, POUT, DRAG, RUN, COLLISION,
    THINKING, WORKING, SORTING, WAITING, SUCCESS, FAILURE,
    BUBBLES, CUBE, STRETCH, NAP, SING, RICE, DANCE, WHALE,
    DOZE, SLEEP, WAKE;

    val path get() = "flutter_assets/assets/pets/dafeiyu/${name.lowercase()}.webp"

    companion object {
        fun forAction(action: PetAnimationAction) = when (action) {
            PetAnimationAction.IDLE -> IDLE
            PetAnimationAction.RUNNING_LEFT, PetAnimationAction.RUNNING_RIGHT -> RUN
            PetAnimationAction.WAVING -> WAVE
            PetAnimationAction.JUMPING -> SUCCESS
            PetAnimationAction.FAILED -> FAILURE
            PetAnimationAction.WAITING -> WAITING
            PetAnimationAction.RUNNING -> WORKING
            PetAnimationAction.REVIEW -> THINKING
        }
    }
}

internal class BuiltinPetMotion {
    private val reactions = listOf(PetClip.WAVE, PetClip.HAPPY, PetClip.SHY, PetClip.LAUGH, PetClip.POUT)
    private val activities = listOf(
        PetClip.BUBBLES, PetClip.CUBE, PetClip.STRETCH, PetClip.NAP,
        PetClip.SING, PetClip.RICE, PetClip.DANCE, PetClip.WHALE
    )
    private var lastActivity: PetClip? = null
    private var lastReaction: PetClip? = null
    private var resting = PetClip.IDLE
    private var sleeping = false
    private var dragging = false

    val current: PetClip get() = when {
        sleeping -> PetClip.SLEEP
        dragging -> PetClip.DRAG
        else -> resting
    }

    fun action(clip: PetClip, loop: Boolean, fallback: PetClip): PetClip? {
        val leavingTool = resting == PetClip.WORKING && clip == PetClip.THINKING
        resting = if (loop) clip else fallback
        if (sleeping || dragging) return null
        return if (leavingTool) PetClip.SORTING else clip
    }

    fun tap(): PetClip {
        if (sleeping) return toggleSleep()
        return reactions.filterNot { it == lastReaction }.random().also { lastReaction = it }
    }

    fun toggleSleep(): PetClip {
        sleeping = !sleeping
        return if (sleeping) PetClip.DOZE else PetClip.WAKE
    }

    fun drag(active: Boolean, impact: Boolean = false): PetClip {
        dragging = active
        return if (!sleeping && impact) PetClip.COLLISION else current
    }

    fun after(clip: PetClip): PetClip {
        if (clip != PetClip.IDLE || current != PetClip.IDLE) return current
        return activities.filterNot { it == lastActivity }.random().also { lastActivity = it }
    }
}

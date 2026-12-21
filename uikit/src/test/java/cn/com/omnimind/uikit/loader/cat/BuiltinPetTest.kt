package cn.com.omnimind.uikit.loader.cat

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BuiltinPetTest {
    @Test
    fun oldDefaultAndMissingFilesResolveToFishWithoutReplacingCustomFiles() {
        val custom = File.createTempFile("pet", ".webp")
        try {
            assertEquals("builtin:dafeiyu", PetSelection.DEFAULT.id)
            assertEquals(PetSelection.DEFAULT, PetSelection.resolve(null, null))
            assertEquals(PetSelection.DEFAULT, PetSelection.resolve("builtin:xiaowan", custom.path))
            assertEquals(PetSelection.DEFAULT, PetSelection.resolve("", "__builtin_xiaowan__"))
            assertEquals(PetSelection("custom:my", custom.path), PetSelection.resolve("custom:my", custom.path))
            assertEquals(custom.path, PetSelection.resolve(null, custom.path).path)
        } finally {
            custom.delete()
        }
        assertEquals(PetSelection.DEFAULT, PetSelection.resolve("custom:my", custom.path))
    }

    @Test
    fun idleAndReactionsDoNotRepeatOrOverrideLiveTasks() {
        val pet = BuiltinPetMotion()
        assertNotEquals(pet.tap(), pet.tap())
        val first = pet.after(PetClip.IDLE)
        assertNotEquals(PetClip.IDLE, first)
        assertEquals(PetClip.IDLE, pet.after(first))
        assertNotEquals(first, pet.after(PetClip.IDLE))
        assertEquals(PetClip.WORKING, pet.action(PetClip.WORKING, true, PetClip.IDLE))
        assertEquals(PetClip.WORKING, pet.after(pet.tap()))
        assertEquals(PetClip.SORTING, pet.action(PetClip.THINKING, true, PetClip.IDLE))
        assertEquals(PetClip.THINKING, pet.after(PetClip.SORTING))
        assertEquals(PetClip.SUCCESS, pet.action(PetClip.SUCCESS, false, PetClip.IDLE))
        assertEquals(PetClip.IDLE, pet.after(PetClip.SUCCESS))
    }

    @Test
    fun wakeAndDragReleaseRestoreTheMostRecentState() {
        val pet = BuiltinPetMotion()
        assertEquals(PetClip.DOZE, pet.toggleSleep())
        assertEquals(PetClip.SLEEP, pet.after(PetClip.DOZE))
        assertNull(pet.action(PetClip.THINKING, true, PetClip.IDLE))
        assertEquals(PetClip.SLEEP, pet.drag(true))
        assertEquals(PetClip.SLEEP, pet.drag(false, impact = true))
        assertEquals(PetClip.WAKE, pet.tap())
        assertEquals(PetClip.THINKING, pet.after(PetClip.WAKE))
        assertEquals(PetClip.DRAG, pet.drag(true))
        assertNull(pet.action(PetClip.WAITING, true, PetClip.IDLE))
        assertEquals(PetClip.COLLISION, pet.drag(false, impact = true))
        assertEquals(PetClip.WAITING, pet.after(PetClip.COLLISION))
    }

    @Test
    fun flingStaysOnScreenAndBubbleChangesSides() {
        assertEquals(32, PetPosition.rebound(-100f, 300))
        assertEquals(268, PetPosition.rebound(400f, 300))
        assertEquals(123, PetPosition.rebound(123f, 300))
        assertEquals(0, PetPosition.rebound(900f, -1))
        assertEquals(88, PetPosition.messageX(0, 80, 8, 160, 360))
        assertEquals(112, PetPosition.messageX(280, 80, 8, 160, 360))
    }

    @Test
    fun eachActionResolvesToABundledAnimatedWebP() {
        assertEquals(PetClip.RUN, PetClip.forAction(PetAnimationAction.RUNNING_RIGHT))
        assertEquals(PetClip.RUN, PetClip.forAction(PetAnimationAction.RUNNING_LEFT))
        assertEquals(PetClip.FAILURE, PetClip.forAction(PetAnimationAction.FAILED))
        val root = File("../ui")
        PetClip.entries.forEach { clip ->
            val asset = File(root, clip.path.removePrefix("flutter_assets/"))
            val header = asset.inputStream().use { it.readNBytes(64) }.toString(Charsets.ISO_8859_1)
            assertTrue(clip.name, header.startsWith("RIFF") && header.contains("WEBPVP8X") &&
                header.contains("ANIM") && header.contains("ANMF"))
        }
    }
}

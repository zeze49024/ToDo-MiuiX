package cn.local.todo.ui

import cn.local.todo.data.AppSettings
import cn.local.todo.domain.Codec
import org.junit.Assert.*
import org.junit.Test

class FeatureGuideProgressTest {
    @Test fun cannotAdvanceOrConfirmWithoutWatching() {
        val progress = FeatureGuideProgress()
        assertEquals(progress, progress.next())
        assertFalse(progress.ready)
        assertFalse(progress.canConfirm)
        assertFalse(FeatureGuideProgress(step = 4, watched = setOf(4)).canConfirm)
    }
    @Test fun allFiveStepsMustBeWatchedBeforeConfirming() {
        var progress = FeatureGuideProgress()
        repeat(FEATURE_GUIDE_STEPS) { step ->
            assertEquals(step, progress.step)
            assertFalse(progress.ready)
            progress = progress.finishStep()
            assertEquals(step == FEATURE_GUIDE_STEPS - 1, progress.canConfirm)
            progress = progress.next()
        }
        assertTrue(progress.canConfirm)
        assertEquals(4, progress.step)
    }
    @Test fun restartingDiscardsPartialPlayback() {
        val interrupted = FeatureGuideProgress().finishStep().next().finishStep()
        assertFalse(interrupted.canConfirm)
        assertEquals(0, FeatureGuideProgress().step)
        assertTrue(FeatureGuideProgress().watched.isEmpty())
    }
    @Test fun existingUsersReceiveGuideAndCompletionSurvivesSettingsSerialization() {
        val old = Codec.decodeFromString<AppSettings>("""{"theme":"DARK","snooze":20}""")
        assertEquals(0, old.featureGuideVersion)
        val done = old.copy(featureGuideVersion = FEATURE_GUIDE_VERSION)
        assertEquals(done, Codec.decodeFromString<AppSettings>(Codec.encodeToString(done)))
        assertEquals(FEATURE_GUIDE_VERSION, done.copy(logo = cn.local.todo.data.AppLogo.A).featureGuideVersion)
        assertEquals(0, done.forBackupRestore().featureGuideVersion)
    }
}

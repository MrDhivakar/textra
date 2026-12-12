package com.dhiva404.textra

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.dhiva404.textra.data.ProfileRepository
import com.dhiva404.textra.data.TextraDb
import com.dhiva404.textra.domain.*
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Run on a device/emulator: ./gradlew connectedDebugAndroidTest */
@RunWith(AndroidJUnit4::class)
class RepositoryTest {
    private lateinit var db: TextraDb
    private lateinit var repo: ProfileRepository

    @Before fun setUp() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), TextraDb::class.java).build()
        repo = ProfileRepository(db.dao())
    }
    @After fun tearDown() = db.close()

    @Test fun elementsAndBindingsPersist() = runBlocking {
        val id = repo.create("P", "com.game", starter = true)
        val els = repo.elements(id); assertEquals(StarterLayout.elements().size, els.size)
        repo.saveKeys(id, DefaultKeyLayout.apply(els))
        assertTrue(repo.keys(id).isNotEmpty())
        repo.saveJoystick(id, JoystickConfig(deadZone = 0.25f)); assertEquals(0.25f, repo.joystick(id).deadZone, 1e-5f)
    }
    @Test fun cascadeDeleteRemovesChildren() = runBlocking {
        val id = repo.create("P", null, starter = true)
        repo.saveKeys(id, DefaultKeyLayout.apply(repo.elements(id)))
        repo.delete(id)
        assertTrue(repo.elements(id).isEmpty()); assertTrue(repo.keys(id).isEmpty())
    }
    @Test fun duplicateCopiesEverything() = runBlocking {
        val id = repo.create("P", null, starter = true)
        repo.saveKeys(id, DefaultKeyLayout.apply(repo.elements(id)))
        val copy = repo.duplicate(id)!!
        assertEquals(repo.elements(id).size, repo.elements(copy).size); assertEquals(repo.keys(id).size, repo.keys(copy).size)
    }
    @Test fun backupRestoreAddsProfiles() = runBlocking {
        repo.create("A", null, starter = true)
        val json = repo.backupJson()
        assertEquals(1, repo.restoreJson(json)); assertEquals(2, repo.count())
    }
    @Test fun sensitivityGlobalAndPerProfile() = runBlocking {
        val id = repo.create("P", null)
        repo.saveGlobalSensitivity(SensitivityProfile(x = 2f))
        assertEquals(2f, repo.effectiveSensitivity(id).x, 1e-5f)
        repo.saveSensitivityFor(id, SensitivityProfile(x = 0.5f)); assertEquals(0.5f, repo.effectiveSensitivity(id).x, 1e-5f)
        repo.useGlobalSensitivity(id); assertEquals(2f, repo.effectiveSensitivity(id).x, 1e-5f)
    }
}

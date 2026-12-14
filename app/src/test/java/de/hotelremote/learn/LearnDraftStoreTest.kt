package de.hotelremote.learn

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import de.hotelremote.Keys
import de.hotelremote.data.RoomPage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class LearnDraftStoreTest {
    private val prefs = ApplicationProvider.getApplicationContext<Application>().getSharedPreferences(LearnDraftStore.PREFS, Context.MODE_PRIVATE)
    private val store = LearnDraftStore(prefs)

    @Test fun keepsOneDraftUntilDeleted() {
        assertNull(store.load())
        val samsung = LearnedCode.of(LearnFamily.SAMSUNG, 0x0707, 2)
        val progress = LearnMachine(RoomPage.TV).apply { restore(mapOf(Keys.VOL_DOWN to code(0x15), "X:Kino" to samsung), samsung.remote) }.state
        store.save(LearnDraft.of(RoomPage.TV, "r", false, "Aconatic", progress))
        val draft = LearnDraftStore(prefs).load()!!
        assertEquals(progress.learned, draft.codes())
        assertEquals(samsung.remote, draft.knownRemote())
        assertEquals("r", draft.roomId)
        store.save(null)
        assertNull(store.load())
    }

    @Test fun unreadableDraftIsDropped() {
        prefs.edit().putString("draft", "{kaputt").commit()
        assertNull(store.load())
        assertEquals(emptyMap<String, Any>(), prefs.all)
    }
}

package io.github.serogee.hive.data.sync

import io.github.serogee.hive.core.api.AccountProfile
import io.github.serogee.hive.core.model.BeeAvatar
import io.github.serogee.hive.core.model.BeeBody
import io.github.serogee.hive.core.model.BeeHeadgear
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest

class ProfileSyncTest {
    private class Server(
        var name: String = "Alex Rivera",
        var avatar: BeeAvatar? = null,
    ) : ProfileRemote {
        var reachable = true
        val sent = mutableListOf<AccountProfile>()

        override suspend fun profile(): AccountProfile {
            if (!reachable) throw IOException("offline")
            return AccountProfile(name, avatar)
        }

        override suspend fun setProfile(profile: AccountProfile) {
            if (!reachable) throw IOException("offline")
            sent += profile
            name = profile.displayName
            avatar = profile.avatar
        }
    }

    private class Phone : AccountNameStore {
        var saved: SavedAccountName? = null

        override suspend fun accountName() = saved

        override suspend fun setAccountName(name: SavedAccountName?) {
            saved = name
        }
    }

    private val server = Server()
    private val phone = Phone()
    private val profiles = ProfileSync(server, phone)

    @Test
    fun `a sync takes the name and avatar that the account keeps`() = runTest {
        val bee = BeeAvatar(body = BeeBody.HEXA, headgear = BeeHeadgear.CROWN)
        server.name = "Ms. Rivera"
        server.avatar = bee
        profiles.sync("ana")
        assertEquals(SavedAccountName("ana", "Ms. Rivera", avatar = bee), phone.saved)
    }

    @Test
    fun `a new name reaches the server at once when it is online`() = runTest {
        val bee = BeeAvatar(body = BeeBody.FLUFFY)
        server.avatar = bee
        assertTrue(profiles.rename("ana", "Ms. Rivera"))
        assertEquals(listOf(AccountProfile("Ms. Rivera", bee)), server.sent)
        assertEquals(SavedAccountName("ana", "Ms. Rivera", avatar = bee), phone.saved)
    }

    @Test
    fun `a name changed offline waits, and the next sync sends it instead of taking the old one`() = runTest {
        server.reachable = false
        assertFalse(profiles.rename("ana", "Ms. Rivera"))
        assertEquals(SavedAccountName("ana", "Ms. Rivera", pending = true), phone.saved)

        val remoteBee = BeeAvatar(body = BeeBody.RISO)
        server.avatar = remoteBee
        server.reachable = true
        profiles.sync("ana")
        assertEquals(listOf(AccountProfile("Ms. Rivera", remoteBee)), server.sent)
        assertEquals("Ms. Rivera", server.name)
        assertEquals(remoteBee, server.avatar)
        assertEquals(SavedAccountName("ana", "Ms. Rivera", avatar = remoteBee), phone.saved)
    }

    @Test
    fun `an avatar changed offline waits, and the next sync merges with the remote name`() = runTest {
        val bee = BeeAvatar(body = BeeBody.RISO, headgear = BeeHeadgear.WIZARD)
        server.reachable = false
        assertFalse(profiles.saveAvatar("ana", "Alex Rivera", bee))
        assertEquals(SavedAccountName("ana", "Alex Rivera", avatar = bee, avatarPending = true), phone.saved)

        server.name = "Ms. Rivera"
        server.reachable = true
        profiles.sync("ana")
        assertEquals(listOf(AccountProfile("Ms. Rivera", bee)), server.sent)
        assertEquals(SavedAccountName("ana", "Ms. Rivera", avatar = bee), phone.saved)
    }

    @Test
    fun `another account never sends the profile of the last one`() = runTest {
        phone.saved = SavedAccountName("ben", "Ben", pending = true, avatar = BeeAvatar(body = BeeBody.FLUFFY), avatarPending = true)
        profiles.sync("ana")
        assertTrue(server.sent.isEmpty())
        assertEquals(SavedAccountName("ana", "Alex Rivera"), phone.saved)
    }

    @Test
    fun `sign-out forgets the saved account profile`() = runTest {
        profiles.sync("ana")
        profiles.forget()
        assertNull(phone.saved)
    }
}

package dev.jdtech.jellyfin.database

import androidx.room3.Dao
import androidx.room3.Insert
import androidx.room3.OnConflictStrategy
import androidx.room3.Query
import dev.jdtech.jellyfin.models.SeerrAccount
import java.util.UUID
import kotlinx.coroutines.flow.Flow

@Dao
interface SeerrDao {
    @Query("SELECT * FROM seerrAccounts WHERE userId = :userId")
    suspend fun getAccount(userId: UUID): SeerrAccount?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAccount(account: SeerrAccount)

    @Query("DELETE FROM seerrAccounts WHERE userId = :userId")
    suspend fun deleteAccount(userId: UUID)

    /** If the current user of the server is logged in to Seerr. */
    @Query(
        "SELECT EXISTS(SELECT 1 FROM seerrAccounts JOIN servers ON servers.currentUserId = seerrAccounts.userId WHERE servers.id = :serverId)",
    )
    fun observeIsConnected(serverId: String): Flow<Boolean>
}

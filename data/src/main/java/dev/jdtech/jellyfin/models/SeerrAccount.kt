package dev.jdtech.jellyfin.models

import androidx.room3.Entity
import androidx.room3.ForeignKey
import androidx.room3.PrimaryKey
import java.util.UUID

/** The login of a Jellyfin user at Seerr, removed together with the user. */
@Entity(
    tableName = "seerrAccounts",
    foreignKeys =
        [
            ForeignKey(
                entity = User::class,
                parentColumns = arrayOf("id"),
                childColumns = arrayOf("userId"),
                onDelete = ForeignKey.CASCADE,
            ),
        ],
)
data class SeerrAccount(
    @PrimaryKey val userId: UUID,
    val address: String,
    val session: String,
)

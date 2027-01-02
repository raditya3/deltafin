package dev.jdtech.jellyfin.models

import dev.jdtech.jellyfin.repository.JellyfinRepository
import java.util.UUID
import org.jellyfin.sdk.model.api.BaseItemDto

data class FindroidPerson(
    val id: UUID,
    val name: String,
    val overview: String,
    val images: FindroidImages,
    val tmdbId: Int? = null,
)

/** The number at TMDB, if the server has sent it. */
val BaseItemDto.tmdbId: Int?
    get() =
        providerIds
            ?.entries
            ?.find { it.key.equals("Tmdb", ignoreCase = true) }
            ?.value
            ?.toIntOrNull()

fun BaseItemDto.toFindroidPerson(repository: JellyfinRepository): FindroidPerson {
    return FindroidPerson(
        id = id,
        name = name.orEmpty(),
        overview = overview.orEmpty(),
        images = toFindroidImages(repository),
        tmdbId = tmdbId,
    )
}

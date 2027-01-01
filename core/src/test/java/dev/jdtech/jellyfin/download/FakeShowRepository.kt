package dev.jdtech.jellyfin.download

import dev.jdtech.jellyfin.models.FindroidEpisode
import dev.jdtech.jellyfin.models.FindroidItem
import dev.jdtech.jellyfin.models.FindroidSeason
import dev.jdtech.jellyfin.models.FindroidSource
import dev.jdtech.jellyfin.models.FindroidSourceType
import dev.jdtech.jellyfin.repository.JellyfinRepository
import dev.jdtech.jellyfin.testing.TestItems
import dev.jdtech.jellyfin.testing.unused
import java.util.UUID
import org.jellyfin.sdk.model.api.ItemFields

/** A show with as many seasons and episodes as needed, every episode is 1000 bytes large. */
class FakeShowRepository : JellyfinRepository by unused() {
    val episodes = mutableMapOf<Int, List<FindroidEpisode>>()
    var nextUp: FindroidEpisode? = null
    var resumable = emptyList<FindroidItem>()
    var error: Exception? = null
    val loadedSeasons = mutableListOf<Int>()

    fun addSeason(number: Int, size: Int, watched: Int = 0) {
        episodes[number] =
            (1..size).map {
                TestItems.episode(
                        id = UUID(number.toLong() + 10, it.toLong()),
                        indexNumber = it,
                        sources = listOf(TestItems.source(id = sourceId(number, it))),
                    )
                    .copy(
                        seasonId = seasonId(number),
                        parentIndexNumber = number,
                        played = it <= watched,
                    )
            }
    }

    fun episode(season: Int, number: Int) = episodes.getValue(season)[number - 1]

    fun replace(season: Int, number: Int, change: (FindroidEpisode) -> FindroidEpisode) {
        episodes[season] =
            episodes.getValue(season).map { if (it.indexNumber == number) change(it) else it }
    }

    override suspend fun getSeasons(seriesId: UUID, offline: Boolean): List<FindroidSeason> {
        error?.let { throw it }
        return episodes.map { (number, episodes) ->
            TestItems.season(seasonId(number))
                .copy(
                    name = "Season $number",
                    indexNumber = number,
                    played = episodes.all { it.played },
                )
        }
    }

    override suspend fun getNextUp(seriesId: UUID?) = listOfNotNull(nextUp)

    override suspend fun getResumeItems() = resumable

    override suspend fun getEpisodes(
        seriesId: UUID,
        seasonId: UUID,
        fields: List<ItemFields>?,
        startItemId: UUID?,
        limit: Int?,
        offline: Boolean,
    ): List<FindroidEpisode> {
        error?.let { throw it }
        val number = episodes.keys.first { seasonId(it) == seasonId }
        loadedSeasons += number
        return episodes.getValue(number)
    }

    companion object {
        fun seasonId(number: Int) = UUID(2, number.toLong())

        // In another order than the episodes, like the random ids of a server
        fun sourceId(season: Int, episode: Int) = "source-$season-${100 - episode}"

        fun local(source: FindroidSource, path: String) =
            TestItems.source(
                id = source.id,
                type = FindroidSourceType.LOCAL,
                path = path,
            )
    }
}

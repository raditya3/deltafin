package dev.jdtech.jellyfin.seerr.domain

import java.io.Serializable

/** Movies and shows have different genres, only some of them have the same number. */
data class SeerrGenre(val id: Int, val name: String, val backdropUrl: String?)

/** Titles that are similar to [title], which the user has watched or requested. */
data class SeerrRecommendation(
    val title: String,
    val isWatched: Boolean,
    val items: List<SeerrMedia>,
)

enum class SeerrSort {
    POPULARITY,
    RATING,
    NEWEST,
}

enum class SeerrPeriod(val firstYear: Int?, val lastYear: Int?) {
    TWENTIES(2020, null),
    TENS(2010, 2019),
    NOUGHTIES(2000, 2009),
    NINETIES(1990, 1999),
    EIGHTIES(1980, 1989),
    OLDER(null, 1979),
}

/** In minutes. Starts at 1, because 0 is used when the length isn't known. */
enum class SeerrLength(val min: Int?, val max: Int?) {
    SHORT(1, 89),
    MEDIUM(90, 120),
    LONG(121, null),
}

/** What to look for without knowing a title. Serializable, so that the interface can keep it. */
data class SeerrFilter(
    val type: SeerrMediaType = SeerrMediaType.MOVIE,
    val sort: SeerrSort = SeerrSort.POPULARITY,
    /** A title has to belong to all of them. */
    val genreIds: Set<Int> = emptySet(),
    val minRating: Int? = null,
    val period: SeerrPeriod? = null,
    /** Only used for movies. */
    val length: SeerrLength? = null,
) : Serializable {
    /** How many things are narrowed down, apart from the type. */
    val count =
        genreIds.size +
            listOfNotNull(minRating, period, length).size +
            if (sort == SeerrSort.POPULARITY) 0 else 1

    /** Keeps what also exists for the other type. */
    fun withType(type: SeerrMediaType, genres: List<SeerrGenre>) =
        copy(
            type = type,
            genreIds = genreIds.filter { id -> genres.any { it.id == id } }.toSet(),
            length = length.takeIf { type == SeerrMediaType.MOVIE },
        )

    companion object {
        val RATINGS = listOf(6, 7, 8)
    }
}

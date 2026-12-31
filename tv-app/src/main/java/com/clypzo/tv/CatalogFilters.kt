package com.clypzo.tv

enum class CatalogSort(val label: String) {
    Latest("Latest"),
    Popular("Popular"),
    TopRated("Top Rated"),
    YearNewest("Year: Newest"),
    TitleAZ("Title: A-Z"),
}

/**
 * Local (client-side) filters applied from the single Filter panel:
 * audio, subtitles, genre, year, minimum rating and sort. There is
 * deliberately no quality filter and no poster quality badge.
 */
data class CatalogFilterState(
    val genre: String = "All",
    val audio: String = "All",
    val subtitle: String = "All",
    val year: String = "All",
    val minRating: Double = 0.0,
    val sort: CatalogSort = CatalogSort.Latest,
) {
    val activeCount: Int
        get() = listOf(genre, audio, subtitle, year).count { it != "All" } +
            (if (minRating > 0) 1 else 0) +
            (if (sort != CatalogSort.Latest) 1 else 0)
}

object CatalogFilters {
    fun options(values: List<String>): List<String> =
        listOf("All") + values.map { it.trim() }.filter { it.isNotBlank() }
            .distinctBy { it.lowercase() }
            .sortedWith(String.CASE_INSENSITIVE_ORDER)

    fun genres(items: List<ContentSummary>): List<String> =
        options(items.flatMap { it.genres })

    fun audioLanguages(items: List<ContentSummary>): List<String> =
        options(items.flatMap { it.languages })

    fun subtitleLanguages(items: List<ContentSummary>): List<String> =
        options(items.flatMap { it.subtitles })

    fun years(items: List<ContentSummary>): List<String> =
        listOf("All") + items.map { it.year }.filter { it.length == 4 }
            .distinct().sortedDescending()

    fun apply(items: List<ContentSummary>, state: CatalogFilterState): List<ContentSummary> {
        // Duplicate type:id rows crash lazy grids (duplicate keys).
        val filtered = items.distinctBy { "${it.type}:${it.id}" }.filter { item ->
            (state.genre == "All" || item.genres.any { it.trim().equals(state.genre, true) }) &&
                (state.audio == "All" || item.languages.any { it.trim().equals(state.audio, true) }) &&
                (state.subtitle == "All" || item.subtitles.any { it.trim().equals(state.subtitle, true) }) &&
                (state.year == "All" || item.year == state.year) &&
                item.rating >= state.minRating
        }
        return when (state.sort) {
            CatalogSort.Latest -> filtered
            CatalogSort.Popular -> filtered.sortedWith(
                compareByDescending<ContentSummary> { it.views }.thenByDescending { it.rating }
            )
            CatalogSort.TopRated -> filtered.sortedWith(
                compareByDescending<ContentSummary> { it.rating }.thenByDescending { it.views }
            )
            CatalogSort.YearNewest -> filtered.sortedWith(
                compareByDescending<ContentSummary> { it.year.toIntOrNull() ?: 0 }
                    .thenBy { it.title.lowercase() }
            )
            CatalogSort.TitleAZ -> filtered.sortedBy { it.title.lowercase() }
        }
    }
}

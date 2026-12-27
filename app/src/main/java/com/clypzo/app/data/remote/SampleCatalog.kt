package com.clypzo.app.data.remote

import com.clypzo.app.data.ContentDetail
import com.clypzo.app.data.ContentSummary
import com.clypzo.app.data.model.MediaType

/**
 * Legal offline/dev fallback: Blender Foundation open movies (CC-BY),
 * streamed from Google's public sample bucket. Used only when the real
 * guest API is unreachable or returns nothing, so Home/Search/Detail never
 * render a dead empty state. Mapped onto the existing [ContentSummary] /
 * [ContentDetail] models — sample ids are prefixed `sample-` so they can
 * never collide with real slugs/tokens.
 */
object SampleCatalog {

    data class SampleMedia(
        val id: String,
        val title: String,
        val streamUrl: String,
        val poster: String,
        val backdrop: String,
        val rating: Double,
        val releaseDate: String,
        val duration: String,
        val storyline: String,
        val genres: List<String>,
    ) {
        fun toSummary(): ContentSummary = ContentSummary(
            title = title,
            slug = id,
            token = null,
            type = MediaType.MOVIES.apiValue,
            poster = poster,
            backdrop = backdrop,
            rating = rating,
            quality = "HD",
            releaseDate = releaseDate,
            genres = genres,
            status = "Completed",
            languages = listOf("English"),
            views = 0,
            subtitleKey = "",
        )

        fun toDetail(): ContentDetail = ContentDetail(
            summary = toSummary(),
            storyline = storyline,
            country = "Netherlands",
            subtitles = emptyList(),
            screenshots = listOf(backdrop),
            cast = emptyList(),
            movieM3u8Url = streamUrl,
            movieEmbedUrl = "",
            subtitleKey = "",
            episodes = emptyList(),
            related = items.filter { it.id != id }.map { it.toSummary() },
        )
    }

    private const val SAMPLE_BASE =
        "https://commondatastorage.googleapis.com/gtv-videos-bucket/sample"

    val items: List<SampleMedia> = listOf(
        SampleMedia(
            id = "sample-big-buck-bunny",
            title = "Big Buck Bunny",
            streamUrl = "$SAMPLE_BASE/BigBuckBunny.mp4",
            poster = "$SAMPLE_BASE/images/BigBuckBunny.jpg",
            backdrop = "$SAMPLE_BASE/images/BigBuckBunny.jpg",
            rating = 7.4,
            releaseDate = "2008-05-20",
            duration = "10min",
            storyline = "A giant rabbit takes revenge on three bullying rodents " +
                "in this Blender Foundation open movie.",
            genres = listOf("Animation", "Comedy", "Family"),
        ),
        SampleMedia(
            id = "sample-sintel",
            title = "Sintel",
            streamUrl = "$SAMPLE_BASE/Sintel.mp4",
            poster = "$SAMPLE_BASE/images/Sintel.jpg",
            backdrop = "$SAMPLE_BASE/images/Sintel.jpg",
            rating = 7.5,
            releaseDate = "2010-09-27",
            duration = "15min",
            storyline = "A young woman crosses frozen wastelands searching for " +
                "the dragon she once rescued.",
            genres = listOf("Animation", "Adventure", "Fantasy"),
        ),
        SampleMedia(
            id = "sample-tears-of-steel",
            title = "Tears of Steel",
            streamUrl = "$SAMPLE_BASE/TearsOfSteel.mp4",
            poster = "$SAMPLE_BASE/images/TearsOfSteel.jpg",
            backdrop = "$SAMPLE_BASE/images/TearsOfSteel.jpg",
            rating = 6.6,
            releaseDate = "2012-09-26",
            duration = "12min",
            storyline = "Scientists in Amsterdam stage a desperate re-enactment " +
                "to stop a robot uprising.",
            genres = listOf("Animation", "Sci-Fi"),
        ),
        SampleMedia(
            id = "sample-elephants-dream",
            title = "Elephants Dream",
            streamUrl = "$SAMPLE_BASE/ElephantsDream.mp4",
            poster = "$SAMPLE_BASE/images/ElephantsDream.jpg",
            backdrop = "$SAMPLE_BASE/images/ElephantsDream.jpg",
            rating = 6.9,
            releaseDate = "2006-03-24",
            duration = "11min",
            storyline = "Two travellers explore a strange, infinite machine in " +
                "the first Blender open movie.",
            genres = listOf("Animation", "Sci-Fi", "Fantasy"),
        ),
    )

    fun summaries(
        type: String? = null,
        query: String? = null,
        limit: Int = 24,
    ): List<ContentSummary> {
        if (!type.isNullOrBlank() && type != MediaType.MOVIES.apiValue) {
            return emptyList()
        }
        val filtered = if (query.isNullOrBlank()) {
            items
        } else {
            items.filter { it.title.contains(query.trim(), ignoreCase = true) }
        }
        return filtered.take(limit.coerceAtLeast(0)).map { it.toSummary() }
    }

    fun trending(limit: Int = 12): Pair<List<ContentSummary>, List<ContentSummary>> {
        val all = summaries(limit = limit)
        return all to all.reversed()
    }

    fun isSampleId(id: String): Boolean = id.startsWith("sample-")

    fun detail(id: String): ContentDetail? =
        items.firstOrNull { it.id == id }?.toDetail()
}

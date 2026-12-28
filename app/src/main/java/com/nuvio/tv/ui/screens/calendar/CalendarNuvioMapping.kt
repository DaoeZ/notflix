package com.nuvio.tv.ui.screens.calendar

import com.nuvio.tv.data.repository.CalendarNuvioShow
import com.nuvio.tv.ui.screens.home.ContinueWatchingItem

/**
 * Serie de «Continuar viendo» para el calendario, sin consultar la red. Solo un siguiente episodio aún no
 * emitido trae fecha; una serie a medias o con el episodio ya emitido va sin ella y cuenta como seguida.
 */
internal fun ContinueWatchingItem.toCalendarNuvioShow(): CalendarNuvioShow? {
    if (this is ContinueWatchingItem.InProgress) {
        return followedShow(progress.contentId, progress.contentType, progress.name, progress.poster, ageRating)
    }
    val info = (this as ContinueWatchingItem.NextUp).info
    if (info.hasAired) return followedShow(info.contentId, info.contentType, info.name, info.poster, info.ageRating)
    val id = info.contentId.trim()
    if (id.isEmpty()) return null
    return CalendarNuvioShow(
        contentId = id,
        seriesName = info.name,
        poster = info.poster,
        season = info.season,
        episode = info.episode,
        episodeTitle = info.episodeTitle,
        released = info.released,
        releaseTimestamp = info.releaseTimestamp,
        contentType = info.contentType,
        ageRating = info.ageRating
    )
}

private fun followedShow(id: String, type: String, name: String, poster: String?, ageRating: String?): CalendarNuvioShow? {
    if (id.isBlank() || type.equals("movie", ignoreCase = true)) return null
    return CalendarNuvioShow(
        contentId = id.trim(), seriesName = name, poster = poster, season = null, episode = null, episodeTitle = null,
        released = null, releaseTimestamp = null, contentType = type, ageRating = ageRating
    )
}

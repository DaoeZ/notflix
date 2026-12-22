package com.notflix.mobile.streams

import com.nuvio.app.core.auth.AuthRepository
import com.nuvio.app.features.profiles.ProfileRepository

/** Captured owner of a draft or published result, including leaving and returning to the same slot. */
internal class NotflixProfileContext {
    val profileId = ProfileRepository.activeProfileId
    private val profile = ProfileRepository.state.value
    private val account = AuthRepository.state.value

    fun isCurrent(): Boolean = ProfileRepository.activeProfileId == profileId &&
        ProfileRepository.state.value === profile && AuthRepository.state.value == account

    /**
     * Same profile and account, even if the profile list was reloaded since (a new but equal state). For
     * read-only data such as the calendar's: reported 21-12, the calendar said «no releases» after going
     * back, because a profile reload made [isCurrent] false until Home was drawn again.
     */
    fun isSameViewer(): Boolean = ProfileRepository.activeProfileId == profileId && AuthRepository.state.value == account
}

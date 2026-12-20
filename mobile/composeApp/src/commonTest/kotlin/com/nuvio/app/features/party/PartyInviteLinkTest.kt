package com.nuvio.app.features.party

import kotlin.test.Test
import kotlin.test.assertEquals

class PartyInviteLinkTest {
    private fun party(title: String = "Dune: Part Two", maxMembers: Int = 8) = ActiveParty(
        id = "p1",
        code = "K7P2QX",
        memberId = "m1",
        hostMemberId = "m1",
        members = listOf(PartyMember("m1", "Ana José"), PartyMember("m2", "Bo")),
        presence = emptyMap(),
        media = PartyMedia(type = "movie", metaId = "tt1", metaType = "movie", title = title, background = "https://image.tmdb.org/t/p/w780/a.jpg", logo = "http://insecure/logo.png"),
        maxMembers = maxMembers,
        connected = true,
    )

    @Test
    fun linkCarriesTicketSnapshot() {
        assertEquals(
            "https://daoez.github.io/party/#K7P2QX?t=Dune%3A%20Part%20Two&h=Ana%20Jos%C3%A9&b=https%3A%2F%2Fimage.tmdb.org%2Ft%2Fp%2Fw780%2Fa.jpg&n=2&m=8",
            party().webInviteLink(),
        )
    }

    @Test
    fun bareCodeWhenNothingToShow() {
        assertEquals("https://daoez.github.io/party/#K7P2QX?h=Ana%20Jos%C3%A9", party(title = "", maxMembers = 0).copy(media = party().media.copy(title = "", background = null)).webInviteLink())
    }
}

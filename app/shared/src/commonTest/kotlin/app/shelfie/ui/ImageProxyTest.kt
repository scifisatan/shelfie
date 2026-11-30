package app.shelfie.ui

import app.shelfie.ui.platform.corsSafeImageUrl
import kotlin.test.Test
import kotlin.test.assertEquals

class ImageProxyTest {
    private val origin = "https://shelfie.example"

    @Test
    fun kitsuCoversGoThroughTheProxyOnTheWeb() {
        assertEquals(
            "$origin/v1/img?url=https%3A%2F%2Fmedia.kitsu.app%2Fanime%2Fposter_images%2F12%2Flarge.jpg",
            corsSafeImageUrl("https://media.kitsu.app/anime/poster_images/12/large.jpg", origin),
        )
    }

    @Test
    fun otherHostsAndNativeAppsLoadDirectly() {
        val anilist = "https://s4.anilist.co/file/anilistcdn/media/anime/cover/large/bx1.jpg"
        assertEquals(anilist, corsSafeImageUrl(anilist, origin))
        val kitsu = "https://media.kitsu.app/anime/poster_images/12/large.jpg"
        assertEquals(kitsu, corsSafeImageUrl(kitsu, null))
        assertEquals("http://media.kitsu.app/x.jpg", corsSafeImageUrl("http://media.kitsu.app/x.jpg", origin))
    }
}

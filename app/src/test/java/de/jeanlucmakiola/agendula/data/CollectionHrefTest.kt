package de.jeanlucmakiola.agendula.data

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

class CollectionHrefTest {

    @Test
    fun `spelling differences name the same collection`() {
        val home = "https://dav.example.com/calendars/user%40example.com/1/"
        assertThat(CollectionHref.same(home, "https://dav.example.com/calendars/user@example.com/1")).isTrue()
        assertThat(CollectionHref.same(home, "https://DAV.example.com:443/calendars/user%40example.com/1/")).isTrue()
    }

    @Test
    fun `odd hosts and characters still compare`() {
        assertThat(CollectionHref.same("https://my_server.lan/cal/1/", "https://my_server.lan/cal/1")).isTrue()
        assertThat(CollectionHref.same("https://my_server.lan/cal/1/", "https://other_server.lan/cal/1/")).isFalse()
        assertThat(CollectionHref.same("https://h.example/kalender/gr%C3%BCn/", "https://h.example/kalender/grün")).isTrue()
        assertThat(CollectionHref.same("https://h.example/cal/[1]/", "https://h.example/cal/[1]")).isTrue()
        assertThat(CollectionHref.same("https://h.example/cal/a%2Fb/", "https://h.example/cal/a/b/")).isFalse()
        assertThat(CollectionHref.same("https://my_server.lan:8443/cal/1/", "https://my_server.lan/cal/1/")).isFalse()
        assertThat(CollectionHref.same("https://h.example/cal/[1]/", "https://H.example/cal/%5B1%5D")).isTrue()
    }

    @Test
    fun `a different path, port or a missing side is not the same`() {
        val home = "https://dav.example.com/calendars/user/1/"
        assertThat(CollectionHref.same(home, "https://dav.example.com/calendars/user/1/tasks/")).isFalse()
        assertThat(CollectionHref.same(home, "https://dav.example.com:8443/calendars/user/1/")).isFalse()
        assertThat(CollectionHref.same(home, null)).isFalse()
        assertThat(CollectionHref.same(null, null)).isFalse()
    }
}

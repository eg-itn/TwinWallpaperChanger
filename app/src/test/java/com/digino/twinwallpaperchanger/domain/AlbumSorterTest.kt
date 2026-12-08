package com.digino.twinwallpaperchanger.domain

import com.digino.twinwallpaperchanger.domain.model.SortCriterion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AlbumSorterTest {
    private val keys = listOf(
        SortKey(1, "IMG_10.jpg", dateTaken = 300, addedAt = 3),
        SortKey(2, "img_2.jpg", dateTaken = null, addedAt = 1),
        SortKey(3, "IMG_9.jpg", dateTaken = 100, addedAt = 2),
    )

    @Test
    fun `이름은 대소문자를 무시하고 숫자를 수 크기로 비교한다`() {
        assertEquals(listOf(2L, 3L, 1L), AlbumSorter.sort(keys, SortCriterion.NAME, ascending = true))
        assertEquals(listOf(1L, 3L, 2L), AlbumSorter.sort(keys, SortCriterion.NAME, ascending = false))
    }

    @Test
    fun `촬영일이 없는 이미지는 방향과 관계없이 끝`() {
        assertEquals(listOf(3L, 1L, 2L), AlbumSorter.sort(keys, SortCriterion.DATE_TAKEN, ascending = true))
        assertEquals(listOf(1L, 3L, 2L), AlbumSorter.sort(keys, SortCriterion.DATE_TAKEN, ascending = false))
    }

    @Test
    fun `추가일 순`() {
        assertEquals(listOf(2L, 3L, 1L), AlbumSorter.sort(keys, SortCriterion.DATE_ADDED, ascending = true))
    }

    @Test
    fun `같은 값은 원래 순서를 유지한다`() {
        val same = listOf(SortKey(5, "a", 1, 1), SortKey(4, "a", 1, 1), SortKey(6, "a", 1, 1))
        assertEquals(listOf(5L, 4L, 6L), AlbumSorter.sort(same, SortCriterion.NAME, ascending = true))
    }

    @Test
    fun `자연 정렬 비교`() {
        val order = AlbumSorter.NaturalOrder
        assertTrue(order.compare("a2", "a10") < 0)
        assertTrue(order.compare("a010", "a9") > 0)
        assertTrue(order.compare("abc", "ABD") < 0)
        assertTrue(order.compare("a", "a1") < 0)
    }
}

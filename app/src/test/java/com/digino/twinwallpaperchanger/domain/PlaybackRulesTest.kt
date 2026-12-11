package com.digino.twinwallpaperchanger.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PlaybackRulesTest {
    private fun items(vararg ids: Long, missing: Set<Long> = emptySet()) =
        ids.map { PlaylistItem(it, it in missing) }

    @Test
    fun `다음과 이전은 끝에서 순환한다`() {
        val list = items(1, 2, 3)
        assertEquals(2L, PlaybackRules.step(list, 1, 1))
        assertEquals(1L, PlaybackRules.step(list, 3, 1))
        assertEquals(3L, PlaybackRules.step(list, 1, -1))
    }

    @Test
    fun `깨진 이미지는 건너뛴다`() {
        val list = items(1, 2, 3, 4, missing = setOf(2, 3))
        assertEquals(4L, PlaybackRules.step(list, 1, 1))
        assertEquals(1L, PlaybackRules.step(list, 4, 1))
        assertEquals(1L, PlaybackRules.step(list, 4, -1))
    }

    @Test
    fun `전부 깨졌거나 비었으면 null`() {
        assertNull(PlaybackRules.step(items(1, 2, missing = setOf(1, 2)), 1, 1))
        assertNull(PlaybackRules.step(emptyList(), null, 1))
    }

    @Test
    fun `재생 가능한 이미지가 하나뿐이면 그 이미지`() {
        assertEquals(2L, PlaybackRules.step(items(1, 2, missing = setOf(1)), 2, 1))
    }

    @Test
    fun `현재 이미지가 없으면 다음은 처음, 이전은 마지막부터`() {
        val list = items(1, 2, 3)
        assertEquals(1L, PlaybackRules.step(list, null, 1))
        assertEquals(3L, PlaybackRules.step(list, null, -1))
        assertEquals(1L, PlaybackRules.step(list, 99, 1))
    }

    @Test
    fun `현재 이미지를 빼면 그다음 이미지가 현재가 된다`() {
        val list = items(1, 2, 3)
        assertEquals(3L, PlaybackRules.afterRemoval(list, removedId = 2, currentId = 2))
        assertEquals(1L, PlaybackRules.afterRemoval(list, removedId = 3, currentId = 3))
        assertEquals(3L, PlaybackRules.afterRemoval(items(1, 2, 3, missing = setOf(1)), removedId = 2, currentId = 2))
    }

    @Test
    fun `다른 이미지를 빼면 현재 이미지는 그대로`() {
        assertEquals(1L, PlaybackRules.afterRemoval(items(1, 2, 3), removedId = 2, currentId = 1))
    }

    @Test
    fun `마지막 한 장을 빼면 null`() {
        assertNull(PlaybackRules.afterRemoval(items(5), removedId = 5, currentId = 5))
    }
    // --- 여러 장 빼기(plan-seldel.md §2) ---

    @Test
    fun `여러 장을 빼도 현재 이미지를 빼지 않으면 그대로`() {
        assertEquals(2L, PlaybackRules.afterRemoval(items(1, 2, 3, 4), removedIds = setOf(1, 3, 4), currentId = 2))
    }

    @Test
    fun `현재 이미지와 그다음 이미지들을 빼면 빼지 않은 다음 이미지가 현재가 된다`() {
        val list = items(1, 2, 3, 4, 5)
        assertEquals(5L, PlaybackRules.afterRemoval(list, removedIds = setOf(2, 3, 4), currentId = 2))
        // 끝에서 처음으로 넘어간다.
        assertEquals(2L, PlaybackRules.afterRemoval(list, removedIds = setOf(4, 5, 1), currentId = 4))
        // 깨진 이미지는 건너뛴다.
        assertEquals(4L, PlaybackRules.afterRemoval(items(1, 2, 3, 4, missing = setOf(3)), removedIds = setOf(1, 2), currentId = 1))
    }

    @Test
    fun `모두 빼거나 남은 이미지가 모두 깨졌으면 null`() {
        assertNull(PlaybackRules.afterRemoval(items(1, 2, 3), removedIds = setOf(1, 2, 3), currentId = 2))
        assertNull(PlaybackRules.afterRemoval(items(1, 2, 3, missing = setOf(3)), removedIds = setOf(1, 2), currentId = 1))
    }
}

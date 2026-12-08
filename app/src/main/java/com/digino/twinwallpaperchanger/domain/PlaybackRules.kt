package com.digino.twinwallpaperchanger.domain

/** 재생 순서상의 이미지 하나. */
data class PlaylistItem(val imageId: Long, val missing: Boolean)

/** 앨범 순서대로 넘기는 규칙(plan.md §5.1). DB와 무관한 순수 로직이다. */
object PlaybackRules {

    /**
     * [currentId]에서 [direction](+1 다음, -1 이전) 방향으로 다음 재생 가능한 이미지를 찾는다.
     * 끝에 닿으면 순환하고, 깨진 이미지는 건너뛴다. 재생 가능한 이미지가 없으면 null.
     * [currentId]가 없거나 목록에 없으면 다음은 첫 이미지, 이전은 마지막 이미지부터 찾는다.
     */
    fun step(items: List<PlaylistItem>, currentId: Long?, direction: Int): Long? {
        require(direction == 1 || direction == -1)
        if (items.isEmpty()) return null
        val size = items.size
        val index = items.indexOfFirst { it.imageId == currentId }
        val start = when {
            index >= 0 -> index
            direction == 1 -> -1
            else -> size
        }
        for (offset in 1..size) {
            val candidate = items[Math.floorMod(start + direction * offset, size)]
            if (!candidate.missing) return candidate.imageId
        }
        return null
    }

    fun firstPlayable(items: List<PlaylistItem>): Long? = items.firstOrNull { !it.missing }?.imageId

    /**
     * [removedId]를 앨범에서 뺀 뒤의 현재 이미지. 현재 이미지를 뺐으면 그다음 재생 가능한 이미지,
     * 남은 이미지가 없으면 null. 다른 이미지를 뺐으면 현재 이미지를 그대로 둔다.
     */
    fun afterRemoval(items: List<PlaylistItem>, removedId: Long, currentId: Long?): Long? {
        if (currentId != removedId) return currentId
        val index = items.indexOfFirst { it.imageId == removedId }
        val remaining = items.filter { it.imageId != removedId }
        if (remaining.isEmpty()) return null
        // 뺀 이미지가 있던 자리에서 다음 방향으로 찾는다.
        val rotated = remaining.drop(index.coerceAtLeast(0)) + remaining.take(index.coerceAtLeast(0))
        return firstPlayable(rotated)
    }
}

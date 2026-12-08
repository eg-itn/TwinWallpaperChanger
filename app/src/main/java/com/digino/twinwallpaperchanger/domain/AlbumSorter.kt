package com.digino.twinwallpaperchanger.domain

import com.digino.twinwallpaperchanger.domain.model.SortCriterion

data class SortKey(val imageId: Long, val displayName: String, val dateTaken: Long?, val addedAt: Long)

/**
 * 앨범 정렬(plan.md §6.3). 결과 순서로 position을 한 번에 다시 쓴다(일회성 재배열).
 * 같은 값끼리는 원래 순서를 유지하고, 촬영일이 없는 이미지는 방향과 관계없이 끝에 둔다.
 */
object AlbumSorter {

    fun sort(keys: List<SortKey>, criterion: SortCriterion, ascending: Boolean): List<Long> {
        val comparator: Comparator<SortKey> = when (criterion) {
            SortCriterion.NAME -> Comparator { a, b -> NaturalOrder.compare(a.displayName, b.displayName) }
            SortCriterion.DATE_ADDED -> compareBy { it.addedAt }
            SortCriterion.DATE_TAKEN -> compareBy { it.dateTaken }
        }
        val directed = if (ascending) comparator else comparator.reversed()
        val sorted = if (criterion == SortCriterion.DATE_TAKEN) {
            keys.filter { it.dateTaken != null }.sortedWith(directed) + keys.filter { it.dateTaken == null }
        } else {
            keys.sortedWith(directed)
        }
        return sorted.map { it.imageId }
    }

    /** 대소문자를 무시하고, 숫자는 수 크기로 비교한다("IMG_2" < "IMG_10"). */
    object NaturalOrder : Comparator<String> {
        override fun compare(a: String, b: String): Int {
            var i = 0
            var j = 0
            while (i < a.length && j < b.length) {
                val ca = a[i]
                val cb = b[j]
                if (ca.isDigit() && cb.isDigit()) {
                    val endA = a.indexOfFirstNonDigit(i)
                    val endB = b.indexOfFirstNonDigit(j)
                    val numA = a.substring(i, endA).trimStart('0')
                    val numB = b.substring(j, endB).trimStart('0')
                    val byLength = numA.length.compareTo(numB.length)
                    if (byLength != 0) return byLength
                    val byDigits = numA.compareTo(numB)
                    if (byDigits != 0) return byDigits
                    i = endA
                    j = endB
                } else {
                    val byChar = ca.lowercaseChar().compareTo(cb.lowercaseChar())
                    if (byChar != 0) return byChar
                    i++
                    j++
                }
            }
            return (a.length - i).compareTo(b.length - j)
        }

        private fun String.indexOfFirstNonDigit(from: Int): Int {
            var k = from
            while (k < length && this[k].isDigit()) k++
            return k
        }
    }
}

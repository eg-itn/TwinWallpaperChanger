package com.digino.twinwallpaperchanger.data

/** 벽시계 시각(ms). 생성일·추가일 기록용. 테스트에서 바꿔 끼운다. */
fun interface Clock {
    fun now(): Long

    companion object {
        val SYSTEM = Clock { System.currentTimeMillis() }
    }
}

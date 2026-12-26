package com.hussein.startup

data class Note(
    val nodeID: Int,
    val nodeName: String,
    val nodeDes: String,
    val pinned: Boolean,
    val updated: Long,
    val color: Int
)

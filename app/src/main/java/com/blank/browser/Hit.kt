package com.blank.browser

data class Hit(
    val title: String,
    val url: String,
    val snippet: String = "",
    val source: String = ""
)

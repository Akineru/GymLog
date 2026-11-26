package com.example.gymlog.data

enum class WeightMode(val labelZh: String) {
    WEIGHTED("普通重量"),
    BODYWEIGHT("自重"),
    BODYWEIGHT_PLUS("负重"),
    PLATE("配重片");

    companion object {
        fun fromStorage(value: String): WeightMode {
            return entries.find { it.name == value } ?: WEIGHTED
        }
    }
}

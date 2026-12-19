package pl.poznan.pyrtransit.data.common

import kotlinx.serialization.json.Json

object AppJson {
    val default: Json = Json {
        ignoreUnknownKeys = true
    }

    val withDefaults: Json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    val lenient: Json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }
}

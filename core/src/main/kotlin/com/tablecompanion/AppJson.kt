package com.tablecompanion

import kotlinx.serialization.json.Json

/** Shared JSON configuration so the server, importer and hub all agree. */
val AppJson: Json = Json {
    encodeDefaults = true
    ignoreUnknownKeys = true
}

package com.tablecompanion.csv

import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction

/**
 * RFC 4180 parser. The imports contain quoted fields with commas and escaped quotes,
 * so splitting on commas is not an option.
 */
object Csv {

    data class Decoded(val text: String, val encoding: String)

    /** Strips a UTF-8 BOM and falls back to Windows-1252 when the bytes are not UTF-8. */
    fun decode(bytes: ByteArray): Decoded {
        val start = if (bytes.size >= 3 &&
            bytes[0] == 0xEF.toByte() &&
            bytes[1] == 0xBB.toByte() &&
            bytes[2] == 0xBF.toByte()
        ) 3 else 0

        val body = if (start == 0) bytes else bytes.copyOfRange(start, bytes.size)
        return try {
            val decoder = Charsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
            Decoded(decoder.decode(ByteBuffer.wrap(body)).toString(), "UTF-8")
        } catch (error: CharacterCodingException) {
            Decoded(String(body, Charset.forName("windows-1252")), "windows-1252")
        }
    }

    fun parse(text: String): List<List<String>> {
        val rows = mutableListOf<List<String>>()
        var row = mutableListOf<String>()
        val field = StringBuilder()
        var inQuotes = false
        var index = 0
        var fieldWasQuoted = false

        fun endField() {
            row.add(field.toString().trim())
            field.setLength(0)
            fieldWasQuoted = false
        }

        fun endRow() {
            endField()
            if (row.any { it.isNotEmpty() }) rows.add(row)
            row = mutableListOf()
        }

        while (index < text.length) {
            val char = text[index]
            when {
                inQuotes && char == '"' && index + 1 < text.length && text[index + 1] == '"' -> {
                    field.append('"')
                    index += 2
                    continue
                }
                inQuotes && char == '"' -> {
                    inQuotes = false
                    index += 1
                    continue
                }
                !inQuotes && char == '"' && field.isEmpty() -> {
                    inQuotes = true
                    fieldWasQuoted = true
                    index += 1
                    continue
                }
                !inQuotes && char == ',' -> {
                    endField()
                    index += 1
                    continue
                }
                !inQuotes && (char == '\r' || char == '\n') -> {
                    if (char == '\r' && index + 1 < text.length && text[index + 1] == '\n') index += 1
                    endRow()
                    index += 1
                    continue
                }
                else -> {
                    field.append(char)
                    index += 1
                }
            }
        }

        if (field.isNotEmpty() || row.isNotEmpty()) endRow()
        return rows
    }
}

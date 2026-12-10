package com.hotspothelper.data.db

import com.hotspothelper.core.model.event.HttpHeader

// Encodes small lists into single text columns.
// Header names cannot contain ':' or newlines and values are stripped of newlines by the parser,
// so "name: value" lines round-trip; anything else is dropped rather than corrupting rows.
object TextCodec {
    fun encodeList(items: List<String>): String = items.filterNot { it.contains('\n') }.joinToString("\n")

    fun decodeList(text: String?): List<String> = text?.takeIf { it.isNotEmpty() }?.split('\n').orEmpty()

    fun encodeCsv(items: List<String>): String = items.filterNot { it.contains(',') }.joinToString(",")

    fun decodeCsv(text: String?): List<String> = text?.takeIf { it.isNotEmpty() }?.split(',').orEmpty()

    fun encodeHeaders(headers: List<HttpHeader>): String = headers
        .filter { !it.name.contains(':') && !it.name.contains('\n') && !it.value.contains('\n') }
        .joinToString("\n") { "${it.name}: ${it.value}" }

    fun decodeHeaders(text: String?): List<HttpHeader> = decodeList(text).mapNotNull { line ->
        val colon = line.indexOf(':')
        if (colon <= 0) null else HttpHeader(line.substring(0, colon), line.substring(colon + 1).trimStart())
    }
}

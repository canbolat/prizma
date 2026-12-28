package com.nismedya.app

import java.nio.ByteBuffer
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction

// UTF-8 değilse Türkçe Windows kodlamasıyla okur
fun decodeText(bytes: ByteArray): String {
    val text = try {
        Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString()
    } catch (e: java.nio.charset.CharacterCodingException) {
        String(bytes, Charset.forName("windows-1254"))
    }
    return text.removePrefix("\uFEFF")
}

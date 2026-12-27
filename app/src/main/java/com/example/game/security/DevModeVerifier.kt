package com.example.game.security

import java.security.MessageDigest

object DevModeVerifier {
    private const val SALT_PREFIX = "tz_gate_9f3c::"
    private const val EXPECTED_DIGEST = "455344e60198f557928344a690fdef37aae43ef51ec8b6b3dbd83393742c998a"

    fun verifyCode(input: String): Boolean {
        val candidate = input.trim()
        if (candidate.isEmpty()) return false
        val digest = sha256Hex(SALT_PREFIX + candidate)
        return constantTimeEquals(digest, EXPECTED_DIGEST)
    }

    private fun sha256Hex(value: String): String {
        val bytes = MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8))
        val chars = CharArray(bytes.size * 2)
        val hex = "0123456789abcdef"
        for (i in bytes.indices) {
            val v = bytes[i].toInt() and 0xFF
            chars[i * 2] = hex[v ushr 4]
            chars[i * 2 + 1] = hex[v and 0x0F]
        }
        return String(chars)
    }

    private fun constantTimeEquals(a: String, b: String): Boolean {
        if (a.length != b.length) return false
        var diff = 0
        for (i in a.indices) {
            diff = diff or (a[i].code xor b[i].code)
        }
        return diff == 0
    }
}

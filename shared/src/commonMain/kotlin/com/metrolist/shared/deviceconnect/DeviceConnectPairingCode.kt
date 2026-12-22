package com.metrolist.shared.deviceconnect

private const val pairingCodePrefix = "MW1-"
private const val pairingCodeAlphabet = "0123456789ABCDEFGHJKMNPQRSTVWXYZ"
private const val pairingCodeDataLength = 10

/** A LAN address shortcut, never an authentication code or pairing approval. */
internal fun encodeDeviceConnectPairingCode(host: String, port: Int): String? {
    val endpoint = parseDeviceConnectEndpoint("$host:$port") ?: return null
    val octets = endpoint.host.split('.').mapNotNull(String::toIntOrNull)
    if (octets.size != 4) return null
    val ip = octets.fold(0L) { value, octet -> (value shl 8) or octet.toLong() }
    val packed = (ip shl 16) or endpoint.port.toLong()
    val digits =
        CharArray(pairingCodeDataLength) { index ->
            val shift = (pairingCodeDataLength - 1 - index) * 5
            pairingCodeAlphabet[((packed shr shift) and 31L).toInt()]
        }.concatToString()
    val check = pairingCodeAlphabet[pairingCodeCheck(digits)]
    return pairingCodePrefix + digits.take(5) + "-" + digits.drop(5) + check
}

internal fun decodeDeviceConnectPairingCode(value: String): DeviceConnectEndpoint? {
    val code = value.trim()
    if (code.length !in 15..16 || !code.startsWith(pairingCodePrefix, ignoreCase = true)) return null
    val word = code.drop(pairingCodePrefix.length).uppercase()
    val digits =
        when (word.length) {
            pairingCodeDataLength + 1 -> word
            pairingCodeDataLength + 2 -> if (word[5] == '-') word.removeRange(5, 6) else return null
            else -> return null
        }
    if (digits.any { it !in pairingCodeAlphabet }) return null
    val data = digits.dropLast(1)
    if (pairingCodeAlphabet[pairingCodeCheck(data)] != digits.last()) return null
    val packed = data.fold(0L) { bits, digit -> (bits shl 5) or pairingCodeAlphabet.indexOf(digit).toLong() }
    if (packed shr 48 != 0L) return null
    val host = (3 downTo 0).joinToString(".") { ((packed shr (16 + it * 8)) and 255).toString() }
    return parseDeviceConnectEndpoint("$host:${packed and 65535}")
}

private fun pairingCodeCheck(digits: String): Int =
    digits.fold(0) { checksum, digit -> (checksum * 13 + pairingCodeAlphabet.indexOf(digit)) % 32 }

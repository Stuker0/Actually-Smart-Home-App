package com.actuallysmarthome.lights.tv

import com.actuallysmarthome.lights.core.Env
import java.util.Base64
import java.io.ByteArrayOutputStream
import java.math.BigInteger
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.Signature
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.security.spec.PKCS8EncodedKeySpec

/**
 * This phone's identity for Google TV / Android TV. The TV remembers the certificate when you pair
 * by typing the code it shows, and from then on accepts commands only from it. Created once, kept
 * in the app's private storage, never leaves the phone.
 */
internal object ClientCert {
    private const val PREFS = "tv_identity"
    val password = "atv".toCharArray()

    class Identity(val key: PrivateKey, val cert: X509Certificate) {
        fun keyStore(): KeyStore = KeyStore.getInstance(KeyStore.getDefaultType()).apply {
            load(null, null)
            setKeyEntry("client", key, password, arrayOf(cert))
        }
    }

    @Volatile private var cached: Identity? = null

    @Synchronized
    fun get(): Identity {
        cached?.let { return it }
        val prefs = Env.platform.settings(PREFS)
        val saved = runCatching {
            val key = KeyFactory.getInstance("RSA").generatePrivate(
                PKCS8EncodedKeySpec(Base64.getDecoder().decode(prefs.get("key"))),
            )
            val cert = parse(Base64.getDecoder().decode(prefs.get("cert")))
            Identity(key, cert)
        }.getOrNull()
        val identity = saved ?: create().also {
            prefs.edit(
                mapOf(
                    "key" to Base64.getEncoder().encodeToString(it.key.encoded),
                    "cert" to Base64.getEncoder().encodeToString(it.cert.encoded),
                ),
            )
        }
        cached = identity
        return identity
    }

    /** A self-signed RSA certificate, built by hand because Android has no public API for it. */
    private fun create(): Identity {
        val pair = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
        val sha256WithRsa = seq(oid(byteArrayOf(0x2A, 0x86.toByte(), 0x48, 0x86.toByte(), 0xF7.toByte(), 0x0D, 0x01, 0x01, 0x0B)), byteArrayOf(0x05, 0x00))
        val name = seq(set(seq(oid(byteArrayOf(0x55, 0x04, 0x03)), tlv(0x0C, "atvremote".toByteArray()))))
        val serial = BigInteger(63, SecureRandom()).add(BigInteger.ONE)
        val tbs = seq(
            tlv(0xA0, tlv(0x02, byteArrayOf(2))), // version 3
            tlv(0x02, serial.toByteArray()),
            sha256WithRsa,
            name,
            seq(tlv(0x17, "250101000000Z".toByteArray()), tlv(0x17, "491231235959Z".toByteArray())),
            name,
            pair.public.encoded, // already a DER SubjectPublicKeyInfo
        )
        val signature = Signature.getInstance("SHA256withRSA").run {
            initSign(pair.private)
            update(tbs)
            sign()
        }
        val der = seq(tbs, sha256WithRsa, tlv(0x03, byteArrayOf(0) + signature))
        return Identity(pair.private, parse(der))
    }

    private fun parse(der: ByteArray) =
        CertificateFactory.getInstance("X.509").generateCertificate(der.inputStream()) as X509Certificate

    // ---- DER encoding --------------------------------------------------------------------

    private fun tlv(tag: Int, content: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(tag)
        val n = content.size
        when {
            n < 0x80 -> out.write(n)
            n < 0x100 -> { out.write(0x81); out.write(n) }
            n < 0x10000 -> { out.write(0x82); out.write(n shr 8); out.write(n and 0xFF) }
            else -> { out.write(0x83); out.write(n shr 16); out.write((n shr 8) and 0xFF); out.write(n and 0xFF) }
        }
        out.write(content)
        return out.toByteArray()
    }

    private fun seq(vararg parts: ByteArray) = tlv(0x30, parts.fold(ByteArray(0)) { a, b -> a + b })
    private fun set(vararg parts: ByteArray) = tlv(0x31, parts.fold(ByteArray(0)) { a, b -> a + b })
    private fun oid(body: ByteArray) = tlv(0x06, body)
}

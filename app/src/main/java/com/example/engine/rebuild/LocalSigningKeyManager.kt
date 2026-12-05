package com.example.engine.rebuild

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.math.BigInteger
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.Signature
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

data class LocalSigningCredentials(
    val privateKey: PrivateKey,
    val certificate: X509Certificate,
    val keystoreFile: File,
    val certSha256Fingerprint: String
)

/**
 * Generates and persists a local RSA-2048 PKCS#12 signing keystore on-device
 * without relying on desktop keytool or internal sun.security APIs.
 */
class LocalSigningKeyManager(private val signingDir: File) {

    companion object {
        private const val KEYSTORE_FILENAME = "reverselab-local-signer.p12"
        private const val KEY_ALIAS = "reverselab_signer"
        private val KEYSTORE_PASSWORD = charArrayOf('r', 'e', 'v', 'e', 'r', 's', 'e', 'l', 'a', 'b')
    }

    fun getOrCreateCredentials(): LocalSigningCredentials {
        signingDir.mkdirs()
        val ksFile = File(signingDir, KEYSTORE_FILENAME)
        val ks = KeyStore.getInstance("PKCS12")

        if (ksFile.exists() && ksFile.length() > 0L) {
            try {
                ksFile.inputStream().use { ks.load(it, KEYSTORE_PASSWORD) }
                val key = ks.getKey(KEY_ALIAS, KEYSTORE_PASSWORD) as? PrivateKey
                val cert = ks.getCertificate(KEY_ALIAS) as? X509Certificate
                if (key != null && cert != null) {
                    return LocalSigningCredentials(
                        privateKey = key,
                        certificate = cert,
                        keystoreFile = ksFile,
                        certSha256Fingerprint = sha256Hex(cert.encoded)
                    )
                }
            } catch (_: Exception) {
                // Regenerate cleanly if corrupted
            }
        }

        val kpg = KeyPairGenerator.getInstance("RSA")
        kpg.initialize(2048, SecureRandom())
        val keyPair = kpg.generateKeyPair()
        val cert = buildSelfSignedX509Certificate(keyPair)

        ks.load(null, null)
        ks.setKeyEntry(KEY_ALIAS, keyPair.private, KEYSTORE_PASSWORD, arrayOf(cert))
        ksFile.outputStream().use { ks.store(it, KEYSTORE_PASSWORD) }

        return LocalSigningCredentials(
            privateKey = keyPair.private,
            certificate = cert,
            keystoreFile = ksFile,
            certSha256Fingerprint = sha256Hex(cert.encoded)
        )
    }

    private fun buildSelfSignedX509Certificate(keyPair: KeyPair): X509Certificate {
        val now = System.currentTimeMillis()
        val notBefore = Date(now - 24L * 60 * 60 * 1000)
        val notAfter = Date(now + 25L * 365 * 24 * 60 * 60 * 1000)

        val serial = BigInteger(63, SecureRandom()).abs().let {
            if (it == BigInteger.ZERO) BigInteger.ONE else it
        }

        // SHA256withRSA AlgorithmIdentifier: OID 1.2.840.113549.1.1.11 + NULL
        val sigAlgId = derSequence(
            derOid(byteArrayOf(0x2A, 0x86.toByte(), 0x48, 0x86.toByte(), 0xF7.toByte(), 0x0D, 0x01, 0x01, 0x0B)),
            derNull()
        )

        val subjectIssuerName = buildDistinguishedName(
            commonName = "Reverse Lab Local Key",
            organization = "Reverse Lab Workstation",
            country = "US"
        )

        val validity = derSequence(
            derUtcTime(notBefore),
            derUtcTime(notAfter)
        )

        val tbsCertificate = derSequence(
            derExplicit(0, derInteger(BigInteger.valueOf(2))), // X.509 v3
            derInteger(serial),
            sigAlgId,
            subjectIssuerName,
            validity,
            subjectIssuerName,
            keyPair.public.encoded
        )

        val signer = Signature.getInstance("SHA256withRSA")
        signer.initSign(keyPair.private)
        signer.update(tbsCertificate)
        val signatureBytes = signer.sign()

        val fullCertDer = derSequence(
            tbsCertificate,
            sigAlgId,
            derBitString(signatureBytes)
        )

        val factory = CertificateFactory.getInstance("X.509")
        return factory.generateCertificate(ByteArrayInputStream(fullCertDer)) as X509Certificate
    }

    private fun buildDistinguishedName(commonName: String, organization: String, country: String): ByteArray {
        val cRdn = derSet(
            derSequence(
                derOid(byteArrayOf(0x55, 0x04, 0x06)), // C (2.5.4.6)
                derPrintableString(country)
            )
        )
        val oRdn = derSet(
            derSequence(
                derOid(byteArrayOf(0x55, 0x04, 0x0A)), // O (2.5.4.10)
                derUtf8String(organization)
            )
        )
        val cnRdn = derSet(
            derSequence(
                derOid(byteArrayOf(0x55, 0x04, 0x03)), // CN (2.5.4.3)
                derUtf8String(commonName)
            )
        )
        return derSequence(cRdn, oRdn, cnRdn)
    }

    private fun derSequence(vararg elements: ByteArray): ByteArray = derTag(0x30, concat(*elements))
    private fun derSet(vararg elements: ByteArray): ByteArray = derTag(0x31, concat(*elements))
    private fun derExplicit(tagNum: Int, inner: ByteArray): ByteArray = derTag(0xA0 or tagNum, inner)
    private fun derOid(oidBytes: ByteArray): ByteArray = derTag(0x06, oidBytes)
    private fun derNull(): ByteArray = byteArrayOf(0x05, 0x00)
    private fun derInteger(value: BigInteger): ByteArray = derTag(0x02, value.toByteArray())
    private fun derUtf8String(s: String): ByteArray = derTag(0x0C, s.toByteArray(Charsets.UTF_8))
    private fun derPrintableString(s: String): ByteArray = derTag(0x13, s.toByteArray(Charsets.US_ASCII))

    private fun derBitString(bytes: ByteArray): ByteArray {
        val out = ByteArray(bytes.size + 1)
        out[0] = 0x00 // zero unused bits
        System.arraycopy(bytes, 0, out, 1, bytes.size)
        return derTag(0x03, out)
    }

    private fun derUtcTime(date: Date): ByteArray {
        val fmt = SimpleDateFormat("yyMMddHHmmss'Z'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        return derTag(0x17, fmt.format(date).toByteArray(Charsets.US_ASCII))
    }

    private fun derTag(tag: Int, content: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(tag)
        val len = content.size
        when {
            len < 128 -> out.write(len)
            len <= 0xFF -> {
                out.write(0x81)
                out.write(len)
            }
            len <= 0xFFFF -> {
                out.write(0x82)
                out.write((len ushr 8) and 0xFF)
                out.write(len and 0xFF)
            }
            else -> {
                out.write(0x83)
                out.write((len ushr 16) and 0xFF)
                out.write((len ushr 8) and 0xFF)
                out.write(len and 0xFF)
            }
        }
        out.write(content)
        return out.toByteArray()
    }

    private fun concat(vararg arrays: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        arrays.forEach { out.write(it) }
        return out.toByteArray()
    }

    private fun sha256Hex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return digest.joinToString(":") { "%02X".format(it) }
    }
}

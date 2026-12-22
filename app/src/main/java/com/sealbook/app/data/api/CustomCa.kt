package com.sealbook.app.data.api

import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.security.MessageDigest
import java.security.cert.CertificateException
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.util.Base64
import java.util.Date

/**
 * A certificate the user chose to trust for their server, such as a home lab's
 * own CA or a self-signed server certificate.
 *
 * Read from PEM or DER, and from a bundle holding several certificates. Every
 * certificate in it is trusted, in place of the public roots; the first one is
 * the one described to the user.
 */
class CustomCa private constructor(val certificates: List<X509Certificate>) {

    private val first: X509Certificate get() = certificates.first()

    /** The first certificate's common name, or its whole subject when it has none. */
    val subject: String
        get() {
            val dn = first.subjectX500Principal.name
            return COMMON_NAME.find(dn)?.groupValues?.get(1)?.replace(ESCAPE, "$1") ?: dn
        }

    /** Formatted as the server logs its certificate, so the two can be compared by eye. */
    val fingerprint: String
        get() = MessageDigest.getInstance("SHA-256").digest(first.encoded)
            .joinToString(":") { "%02X".format(it) }

    val notAfter: Date get() = first.notAfter

    val der: List<ByteArray> get() = certificates.map { it.encoded }

    val pem: String
        get() = certificates.joinToString("") { cert ->
            val body = Base64.getMimeEncoder(64, "\n".toByteArray()).encodeToString(cert.encoded)
            "-----BEGIN CERTIFICATE-----\n$body\n-----END CERTIFICATE-----\n"
        }

    /** A file that could not be used, with a message fit to show as it is. */
    class Invalid(message: String) : Exception(message)

    companion object {
        // An RFC 2253 name, where a comma inside a value is backslash-escaped.
        private val COMMON_NAME = Regex("""(?:^|,)CN=((?:\\.|[^,])*)""")
        private val ESCAPE = Regex("""\\(.)""")

        /** Far beyond any real CA bundle; stops a wrong file being read whole into memory. */
        const val MAX_BYTES = 256 * 1024

        fun read(input: InputStream): CustomCa {
            val buffer = ByteArrayOutputStream()
            val chunk = ByteArray(8 * 1024)
            while (true) {
                val n = input.read(chunk)
                if (n < 0) break
                buffer.write(chunk, 0, n)
                if (buffer.size() > MAX_BYTES) throw Invalid("That file is too large to be a certificate.")
            }
            return parse(buffer.toByteArray())
        }

        fun parse(bytes: ByteArray): CustomCa {
            if (bytes.isEmpty()) throw Invalid("That file is empty.")
            val certificates = try {
                CertificateFactory.getInstance("X.509")
                    .generateCertificates(bytes.inputStream())
                    .filterIsInstance<X509Certificate>()
            } catch (_: CertificateException) {
                throw Invalid("That file is not a certificate. Choose a .pem, .crt or .cer file.")
            }
            if (certificates.isEmpty()) throw Invalid("No certificate was found in that file.")
            return CustomCa(certificates)
        }
    }
}

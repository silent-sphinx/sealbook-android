package com.sealbook.app

import com.sealbook.app.data.api.CustomCa
import java.util.Base64
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class CustomCaTest {

    private val pem = """
        -----BEGIN CERTIFICATE-----
        MIIBbDCCARKgAwIBAgIUai88QCPfCUny3GbWLt9NmjDCP6UwCgYIKoZIzj0EAwIw
        GzEZMBcGA1UEAwwQU2VhbGJvb2sgVGVzdCBDQTAgFw0yNjExMTkxMjIzNDBaGA8y
        MTI2MTAyNjEyMjM0MFowGzEZMBcGA1UEAwwQU2VhbGJvb2sgVGVzdCBDQTBZMBMG
        ByqGSM49AgEGCCqGSM49AwEHA0IABC9Od1AdHN/Z4fEtkbbs/oBg09qGSVMjLkjp
        VHfWB6Y8y6OWIILcwq1swEOsd23Df3ueJwnsGN/tqkxV42d/V3mjMjAwMB0GA1Ud
        DgQWBBSZ3v42WYrn2gMw9BLE1efd2GF5LTAPBgNVHRMBAf8EBTADAQH/MAoGCCqG
        SM49BAMCA0gAMEUCIB4zSacgbLV+NpYAKR6Jv6KxebLAr2NBNnPH6Goz7FaRAiEA
        nzFIRXjif3OPkUbXSgv0LEr9/IULDju2+B2gl50bWwA=
        -----END CERTIFICATE-----
    """.trimIndent() + "\n"

    // From `openssl x509 -noout -fingerprint -sha256`, which is also how the server logs it.
    private val fingerprint =
        "C1:44:A2:14:C4:4F:9A:68:F4:90:8F:F1:50:6E:E9:42:B8:4F:62:95:32:94:94:43:83:4D:67:B7:DD:B7:E6:44"

    private fun der(): ByteArray = Base64.getMimeDecoder().decode(
        pem.lines().filter { it.isNotBlank() && !it.startsWith("-----") }.joinToString(""),
    )

    @Test
    fun `a PEM certificate is described by its common name and fingerprint`() {
        val ca = CustomCa.parse(pem.toByteArray())
        assertEquals("Sealbook Test CA", ca.subject)
        assertEquals(fingerprint, ca.fingerprint)
        assertEquals(1, ca.der.size)
    }

    @Test
    fun `a DER certificate reads the same as its PEM`() {
        val ca = CustomCa.parse(der())
        assertEquals(fingerprint, ca.fingerprint)
        assertArrayEquals(der(), ca.der.single())
    }

    @Test
    fun `the stored PEM reads back to the same certificate`() {
        val again = CustomCa.parse(CustomCa.parse(der()).pem.toByteArray())
        assertEquals(fingerprint, again.fingerprint)
    }

    @Test
    fun `every certificate in a bundle is kept`() {
        val ca = CustomCa.parse((pem + pem).toByteArray())
        assertEquals(2, ca.der.size)
        assertEquals(2, CustomCa.parse(ca.pem.toByteArray()).der.size)
    }

    @Test
    fun `a file that is not a certificate is refused with a reason`() {
        val empty = assertThrows(CustomCa.Invalid::class.java) { CustomCa.parse(ByteArray(0)) }
        assertEquals("That file is empty.", empty.message)
        assertThrows(CustomCa.Invalid::class.java) { CustomCa.parse("not a certificate".toByteArray()) }
    }

    @Test
    fun `an oversized file is refused before it is read whole`() {
        val big = ByteArray(CustomCa.MAX_BYTES + 1)
        assertThrows(CustomCa.Invalid::class.java) { CustomCa.read(big.inputStream()) }
    }
}

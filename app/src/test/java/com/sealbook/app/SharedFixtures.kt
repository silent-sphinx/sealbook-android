package com.sealbook.app

import java.io.File

/**
 * Payloads and documents every Sealbook client must agree on, read from the
 * sibling `sealbook` checkout rather than copied in as literals.
 *
 * A literal copied from another client stops being evidence the moment that
 * client changes: these tests and the Rust and TypeScript ones read the same
 * bytes. The checkout is already required to build the native library.
 */
object SharedFixtures {

    private val root: File by lazy {
        val candidates = listOf(
            File("../sealbook/crates/sealbook-protocol/fixtures"),
            File("../../sealbook/crates/sealbook-protocol/fixtures"),
        )
        candidates.firstOrNull { it.isDirectory }?.canonicalFile
            ?: error(
                "shared fixtures not found; check out sealbook beside this repo " +
                    "(looked in ${candidates.map { it.absolutePath }})"
            )
    }

    fun read(name: String): String {
        val file = File(root, name)
        require(file.isFile) { "no shared fixture $name at ${file.absolutePath}" }
        return file.readText()
    }
}

package dev.nullsect0r.blindspot.packs

import android.util.Base64
import org.bouncycastle.crypto.generators.Ed25519KeyPairGenerator
import org.bouncycastle.crypto.params.Ed25519KeyGenerationParameters
import org.bouncycastle.crypto.params.Ed25519PrivateKeyParameters
import org.bouncycastle.crypto.params.Ed25519PublicKeyParameters
import org.bouncycastle.crypto.signers.Ed25519Signer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.security.SecureRandom

@RunWith(RobolectricTestRunner::class)
class SignatureTest {
    private val pair = Ed25519KeyPairGenerator().apply { init(Ed25519KeyGenerationParameters(SecureRandom())) }.generateKeyPair()
    private val pub = (pair.public as Ed25519PublicKeyParameters).encoded

    private fun sign(msg: ByteArray): String {
        val s = Ed25519Signer(); s.init(true, pair.private as Ed25519PrivateKeyParameters); s.update(msg, 0, msg.size)
        return Base64.encodeToString(s.generateSignature(), Base64.NO_WRAP)
    }

    @Test fun accepts_the_signed_manifest_and_rejects_a_changed_one() {
        val manifest = """{"schema":"blindspot-pack/1","region":"oregon"}""".toByteArray()
        val sig = sign(manifest)
        assertTrue(PackStore.verifySignature(pub, manifest, sig))
        assertFalse(PackStore.verifySignature(pub, manifest + ' '.code.toByte(), sig))
        assertFalse(PackStore.verifySignature(pub, manifest, "not base64 !!"))
    }

    @Test fun bundled_key_is_32_bytes() {
        val ctx = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()
        assertEquals(32, PackStore.publicKey(ctx).size)
    }

    @Test fun sha256_matches_the_known_value() {
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", PackStore.sha256("abc".byteInputStream()))
    }
}

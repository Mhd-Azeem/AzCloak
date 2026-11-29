package az.cloak

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.security.spec.X509EncodedKeySpec
import java.time.Instant
import java.util.Base64

internal object ConsentRecord {
    val restrictions = listOf("AI image editing", "face swapping", "deepfake generation",
        "AI model training, fine-tuning or dataset inclusion", "unauthorized manipulation")
    private const val alias = "az.cloak.consent.es256.v1"
    private const val namespace = "https://aztechnova.pages.dev/ns/consent/1.0/"
    private const val declarationPrefix = "This image contains a digital consent restriction. The issuer prohibits "
    private val empty = ByteArray(0)
    private val hex = "0123456789abcdef"

    private fun encode(bytes: ByteArray) = Base64.getEncoder().encodeToString(bytes)
    private fun decode(value: String) = Base64.getDecoder().decode(value)
    private fun hex(bytes: ByteArray) = buildString {
        bytes.forEach { b -> append(hex[b.toInt() shr 4 and 15]); append(hex[b.toInt() and 15]) }
    }
    private fun hash(bytes: ByteArray) = hex(MessageDigest.getInstance("SHA-256").digest(bytes))
    fun validMask(mask: Int) = mask in 1..31 || mask == 63
    private fun protocol(mask: Int) = if (mask == 63) "2" else "1"
    fun marker(flags: Int) = byteArrayOf(flags.toByte()) + ByteArray(8).also(SecureRandom()::nextBytes)
    fun flags(mask: Int) = restrictions.filterIndexed { index, _ -> mask and (1 shl index) != 0 }
    private fun declaration(mask: Int): String {
        if (mask == 63) return Engine.consent(5, empty, empty).decodeToString()
        val selected = flags(mask).map { if (it.startsWith("AI model training")) "AI model training" else it }
        val terms = if (selected.size == 1) selected.first() else
            selected.dropLast(1).joinToString(", ") + " and " + selected.last()
        return declarationPrefix + terms + " without explicit permission."
    }
    private fun packet(fields: List<String>, signature: String): String =
        "<x:xmpmeta xmlns:x=\"adobe:ns:meta/\"><rdf:RDF xmlns:rdf=\"http://www.w3.org/1999/02/22-rdf-syntax-ns#\">" +
        "<rdf:Description rdf:about=\"\" xmlns:az=\"$namespace\">" +
        "<az:Protocol>${fields[0]}</az:Protocol><az:Identifier>${fields[1]}</az:Identifier>" +
        "<az:Restrictions>${fields[2]}</az:Restrictions><az:Created>${fields[3]}</az:Created>" +
        "<az:Issuer>${fields[4]}</az:Issuer><az:Application>${fields[5]}</az:Application>" +
        "<az:Declaration>${declaration(fields[2].toInt())}</az:Declaration>" +
        (if (fields[0] == "2") Engine.consent(6, empty, empty).decodeToString() else "") +
        "<az:Algorithm>ECDSA-P256-SHA256</az:Algorithm><az:ImageDigest>${fields[6]}</az:ImageDigest>" +
        "<az:ConsentRecord>${encode(fields.joinToString("\n").encodeToByteArray())}</az:ConsentRecord>" +
        "<az:Signature>$signature</az:Signature></rdf:Description></rdf:RDF></x:xmpmeta>"

    @Synchronized
    private fun signingKey(): KeyStore.PrivateKeyEntry {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        if (!store.containsAlias(alias)) {
            KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, "AndroidKeyStore").apply {
                initialize(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_SIGN)
                    .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
                    .setDigests(KeyProperties.DIGEST_SHA256).build())
                generateKeyPair()
            }
        }
        return store.getEntry(alias, null) as KeyStore.PrivateKeyEntry
    }

    fun seal(image: ByteArray, marker: ByteArray, watermarked: Boolean): ByteArray {
        val canonical = Engine.consent(0, image, empty)
        val key = signingKey()
        val publicKey = key.certificate.publicKey.encoded
        val fields = listOf(protocol(marker[0].toInt()), hex(marker.copyOfRange(1, 9)), marker[0].toString(),
            Instant.ofEpochSecond(Instant.now().epochSecond).toString(), hash(publicKey), "0.6.0",
            hash(canonical), encode(publicKey), if (watermarked) "1" else "0")
        val signature = Signature.getInstance("SHA256withECDSA").run {
            initSign(key.privateKey)
            update(fields.joinToString("\n").encodeToByteArray())
            encode(sign())
        }
        return Engine.consent(2, image, packet(fields, signature).encodeToByteArray())
    }

    data class Inspection(val valid: Boolean, val report: String)

    fun inspect(image: ByteArray, recovered: ByteArray): Inspection {
        val waterStatus = if (recovered.size == 9) "Watermark detected, format ${protocol(recovered[0].toInt())}. Marker ID: " +
            hex(recovered.copyOfRange(1, 9)) + "\n" + (if (recovered[0].toInt() == 63)
                "Editing consent: NOT GRANTED · all image modifications · AI training prohibited · explicit authorization required"
             else flags(recovered[0].toInt()).joinToString("\n"))
            else "Watermark not detected"
        val xml = try { Engine.consent(1, image, empty).decodeToString() }
                  catch (_: IllegalArgumentException) {
                      return Inspection(false, "Metadata verification unsupported or damaged\n$waterStatus")
                  }
        if (xml.isEmpty()) return Inspection(false,
            if (recovered.size == 9) "Partial restriction recovery · metadata missing · unsigned watermark\n$waterStatus"
            else "No supported restriction detected · metadata missing\n$waterStatus\nAbsence does not grant permission.")
        return try {
            fun read(tag: String) = requireNotNull(Regex("<az:$tag>([A-Za-z0-9+/=]+)</az:$tag>")
                .find(xml)).groupValues[1]
            val payload = decode(read("ConsentRecord"))
            val fields = payload.decodeToString().split("\n")
            require(fields.size == 9 && fields[0] == protocol(fields[2].toInt()) && fields[1].matches(Regex("[0-9a-f]{16}")) &&
                validMask(fields[2].toInt()) && fields[8] in listOf("0", "1"))
            Instant.parse(fields[3])
            val publicKey = decode(fields[7])
            val signature = read("Signature")
            val key = KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(publicKey))
            val valid = packet(fields, signature) == xml && hash(publicKey) == fields[4] &&
                Signature.getInstance("SHA256withECDSA").run {
                    initVerify(key)
                    update(payload)
                    verify(decode(signature))
                }
            val unchanged = hash(Engine.consent(0, image, empty)) == fields[6]
            val markerValid = fields[8] == "0" || (recovered.size == 9 &&
                recovered[0].toString() == fields[2] && hex(recovered.copyOfRange(1, 9)) == fields[1])
            Inspection(valid && unchanged && markerValid,
                "Restriction detected · XMP found\nID ${fields[1]} · record ${fields[0]} · app ${fields[5]}\n" +
                "${fields[3]}\nIssuer key ${fields[4]}\n" + declaration(fields[2].toInt()) + "\n" +
                (if (valid) "Signature valid · local signing key" else "Signature invalid") + "\n" +
                (if (unchanged) "Image content matches" else "Content modified") + "\n" + waterStatus +
                "\nContent Credentials unsupported")
        } catch (_: Exception) {
            Inspection(false, "Restriction metadata found · signature invalid or format unsupported\n$waterStatus")
        }
    }
}

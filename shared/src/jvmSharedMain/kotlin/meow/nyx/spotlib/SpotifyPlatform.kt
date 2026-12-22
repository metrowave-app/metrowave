package meow.nyx.spotlib

import com.metrolist.shared.network.sharedHttpEngine
import io.ktor.client.engine.HttpClientEngine
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

internal actual val spotifyHttpEngine: HttpClientEngine get() = sharedHttpEngine

internal actual fun spotifyHmacSha1(
    key: ByteArray,
    data: ByteArray,
): ByteArray = Mac.getInstance("HmacSHA1").apply { init(SecretKeySpec(key, "HmacSHA1")) }.doFinal(data)

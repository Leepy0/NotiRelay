package io.github.leepy0.notirelay.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Log
import java.io.File
import java.security.KeyStore
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Android Keystore(AES-GCM)로 암호화한 파일 저장. 메일 앱 비밀번호를 넣어 둔다.
 * 열쇠는 폰의 보안 영역에만 있고 꺼낼 수 없어서, 파일을 복사해 가도 다른 기기에서는 풀 수 없다.
 * 값은 로그, 설정 파일, Drive 어디에도 쓰지 않는다
 */
object SecureStore {
    private const val TAG = "SecureStore"
    private const val KEY_ALIAS = "notirelay_secure"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val IV_LEN = 12

    private fun file(ctx: Context, name: String) = File(ctx.filesDir, "$name.enc")

    fun write(ctx: Context, name: String, plain: String): Boolean = try {
        val cipher = Cipher.getInstance(TRANSFORMATION).apply { init(Cipher.ENCRYPT_MODE, key()) }
        val enc = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        file(ctx, name).writeText(Base64.getEncoder().encodeToString(cipher.iv + enc))
        true
    } catch (e: Exception) {
        Log.e(TAG, "암호화 저장 실패: ${e.javaClass.simpleName}")
        false
    }

    fun read(ctx: Context, name: String): String? {
        val f = file(ctx, name)
        if (!f.isFile) return null
        return try {
            val payload = Base64.getDecoder().decode(f.readText())
            val cipher = Cipher.getInstance(TRANSFORMATION).apply {
                init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, payload, 0, IV_LEN))
            }
            cipher.doFinal(payload, IV_LEN, payload.size - IV_LEN).toString(Charsets.UTF_8)
        } catch (e: Exception) {
            Log.e(TAG, "복호화 실패: ${e.javaClass.simpleName}")
            null
        }
    }

    fun delete(ctx: Context, name: String) {
        file(ctx, name).delete()
    }

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(
                KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .build(),
            )
        }.generateKey()
    }
}
